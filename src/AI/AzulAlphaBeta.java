package AI;

import Model.AzulModel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/** Minimax for classic two-player Azul. */
public final class AzulAlphaBeta {
  public static final int DEFAULT_DEPTH = 2;
  private static final Comparator<AzulAction> DESTINATION_ORDER =
      Comparator.comparingInt(AzulAction::getDestination);
  private final AzulStateEncoder encoder = new AzulStateEncoder();
  private final Evaluator<?> evaluator;
  private final boolean crossesRounds;
  private final AzulSearchDepth depth;

  public AzulAlphaBeta(AzulNnue network, int depth) {
    this(network, AzulSearchDepth.fixed(depth));
  }

  public AzulAlphaBeta(AzulNnue network, AzulSearchDepth depth) {
    this(evaluatorFor(network), network.paper() != null, depth);
  }

  private AzulAlphaBeta(Evaluator<?> evaluator, boolean crossesRounds, AzulSearchDepth depth) {
    this.evaluator = evaluator;
    this.crossesRounds = crossesRounds;
    this.depth = Objects.requireNonNull(depth);
  }

  static AzulAlphaBeta forPaper(AzulPaperNetwork network, int depth) {
    return forPaper(network, AzulSearchDepth.fixed(depth));
  }

  static AzulAlphaBeta forPaper(AzulPaperNetwork network, AzulSearchDepth depth) {
    return new AzulAlphaBeta(paperEvaluator(network), true, depth);
  }

  static AzulAlphaBeta forPaperProjection(AzulSearchDepth depth) {
    return new AzulAlphaBeta((game, seat, parent) -> {
      float projection = AzulNnueFeatures.encode(game, seat).heuristic();
      return new Evaluation<>(null, AzulNnue.estimateProjection(projection), false);
    }, true, depth);
  }

  public AzulAction chooseMove(AzulModel model) {
    if (depth.exactRound()) {
      return new AzulRoundSearch(encoder, this::roundEndValue, model).chooseMove(model);
    }
    return chooseMove(model, evaluator);
  }

  private float roundEndValue(AzulModel model, int player) {
    if (crossesRounds) {
      AzulRoundRefill.finishRound(model);
      if (model.isGameOver()) {
        return AzulGameResult.from(model, player).searchValue();
      }
    }
    return evaluator.evaluate(model, player, null).value();
  }

  private <A> AzulAction chooseMove(AzulModel model, Evaluator<A> positionEvaluator) {
    List<AzulAction> actions = encoder.legalActions(model);
    if (actions.isEmpty()) {
      throw new IllegalArgumentException("Search requires a live state with legal draft actions");
    }
    int player = model.getCurrentPlayer();
    A root = positionEvaluator.evaluate(model, player, null).accumulator();
    List<Candidate<A>> candidates = new ArrayList<>(actions.size());
    for (AzulAction action : actions) {
      candidates.add(new Candidate<>(action, successor(model, action, player, root, positionEvaluator)));
    }
    candidates.sort(Comparator.comparingDouble(
        (Candidate<A> candidate) -> candidate.node().evaluation().value()).reversed());

    AzulAction best = candidates.get(0).action();
    float alpha = Float.NEGATIVE_INFINITY;
    float upperBound = crossesRounds ? Float.POSITIVE_INFINITY : 1.0f;
    for (Candidate<A> candidate : candidates) {
      float score = minimax(candidate.node(), player, depth.drafts() - 1, alpha, upperBound,
          positionEvaluator);
      if (score > alpha) {
        alpha = score;
        best = candidate.action();
      }
      if (alpha == upperBound) {
        break;
      }
    }
    return best;
  }

  private <A> float minimax(Node<A> node, int player, int remaining, float alpha, float beta,
      Evaluator<A> positionEvaluator) {
    if (remaining == 0 || node.evaluation().stop()) {
      return node.evaluation().value();
    }
    boolean maximizing = node.model().getCurrentPlayer() == player;
    float best = maximizing ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
    List<AzulAction> actions = encoder.legalActions(node.model());
    actions.sort(DESTINATION_ORDER);
    for (AzulAction action : actions) {
      Node<A> child = successor(node.model(), action, player, node.evaluation().accumulator(),
          positionEvaluator);
      float score = minimax(child, player, remaining - 1, alpha, beta, positionEvaluator);
      if (maximizing) {
        best = Math.max(best, score);
        alpha = Math.max(alpha, best);
      } else {
        best = Math.min(best, score);
        beta = Math.min(beta, best);
      }
      if (alpha >= beta) {
        break;
      }
    }
    return best;
  }

  private <A> Node<A> successor(AzulModel parent, AzulAction action, int player, A accumulator,
      Evaluator<A> positionEvaluator) {
    AzulModel model = parent.copy();
    action.apply(model);
    if (crossesRounds && model.isRoundOver()) {
      AzulRoundRefill.finishRound(model);
      if (model.isGameOver()) {
        float value = AzulGameResult.from(model, player).searchValue();
        return new Node<>(model, new Evaluation<>(null, value, true));
      }
    }
    return new Node<>(model, positionEvaluator.evaluate(model, player, accumulator));
  }

  private static Evaluator<?> evaluatorFor(AzulNnue network) {
    if (network == null) {
      throw new IllegalArgumentException("An NNUE network is required");
    }
    if (network.paper() != null) {
      return paperEvaluator(network.paper());
    }
    Evaluator<AzulNnue.Accumulator> legacy = (game, player, parent) -> {
      AzulNnueFeatures.Position position = AzulNnueFeatures.encode(game, player);
      if (position.outcome() != null) {
        return new Evaluation<>(null, position.outcome(), true);
      }
      AzulNnue.Accumulator accumulator = network.accumulate(position, parent);
      return new Evaluation<>(accumulator, network.estimate(position, accumulator), position.roundOver());
    };
    return legacy;
  }

  private static Evaluator<AzulPaperNetwork.Accumulator> paperEvaluator(AzulPaperNetwork network) {
    return (game, player, parent) -> {
      AzulPaperFeatures.Position position = AzulPaperFeatures.encode(game, player);
      AzulPaperNetwork.Accumulator accumulator = network.accumulate(position, parent);
      return new Evaluation<>(accumulator, network.estimate(accumulator), false);
    };
  }

  @FunctionalInterface
  private interface Evaluator<A> {
    Evaluation<A> evaluate(AzulModel game, int player, A parent);
  }

  private record Evaluation<A>(A accumulator, float value, boolean stop) {}

  private record Candidate<A>(AzulAction action, Node<A> node) {}

  private record Node<A>(AzulModel model, Evaluation<A> evaluation) {}
}
