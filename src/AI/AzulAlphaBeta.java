package AI;

import Model.AzulModel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Depth-limited minimax over the visible drafts in the current round. */
public final class AzulAlphaBeta {
  public static final int DEFAULT_DEPTH = 2;
  private static final Comparator<AzulAction> DESTINATION_ORDER =
      Comparator.comparingInt(AzulAction::getDestination);
  private final AzulStateEncoder encoder = new AzulStateEncoder();
  private final AzulNnue network;
  private final int depth;

  public AzulAlphaBeta(AzulNnue network, int depth) {
    if (network == null || depth < 1) {
      throw new IllegalArgumentException("An NNUE network and a positive search depth are required");
    }
    this.network = network;
    this.depth = depth;
  }

  public AzulAction chooseMove(AzulModel model) {
    List<AzulAction> actions = encoder.legalActions(model);
    if (actions.isEmpty()) {
      throw new IllegalArgumentException("Search requires a live state with legal draft actions");
    }
    int player = model.getCurrentPlayer();
    AzulNnue.Accumulator root = network.accumulate(AzulNnueFeatures.encode(model, player), null);
    List<Candidate> candidates = new ArrayList<>(actions.size());
    for (AzulAction action : actions) {
      candidates.add(new Candidate(action, successor(model, action, player, root)));
    }
    candidates.sort(Comparator.comparingDouble((Candidate candidate) -> candidate.node().value())
        .reversed());

    AzulAction best = candidates.get(0).action();
    float alpha = Float.NEGATIVE_INFINITY;
    for (Candidate candidate : candidates) {
      float score = minimax(candidate.node(), player, depth - 1, alpha, 1.0f);
      if (score > alpha) {
        alpha = score;
        best = candidate.action();
      }
      if (alpha == 1.0f) {
        break;
      }
    }
    return best;
  }

  private float minimax(Node node, int player, int remaining, float alpha, float beta) {
    if (remaining == 0 || node.roundOver()) {
      return node.value();
    }
    boolean maximizing = node.model().getCurrentPlayer() == player;
    float best = maximizing ? -1.0f : 1.0f;
    List<AzulAction> actions = encoder.legalActions(node.model());
    actions.sort(DESTINATION_ORDER);
    for (AzulAction action : actions) {
      Node child = successor(node.model(), action, player, node.accumulator());
      float score = minimax(child, player, remaining - 1, alpha, beta);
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

  private Node successor(
      AzulModel parent, AzulAction action, int player, AzulNnue.Accumulator accumulator) {
    AzulModel model = parent.copy();
    action.apply(model);
    AzulNnueFeatures.Position position = AzulNnueFeatures.encode(model, player);
    if (position.outcome() != null) {
      return new Node(model, null, true, position.outcome());
    }
    AzulNnue.Accumulator updated = network.accumulate(position, accumulator);
    return new Node(model, updated, position.roundOver(), network.estimate(position, updated));
  }

  private record Candidate(AzulAction action, Node node) {}

  private record Node(
      AzulModel model, AzulNnue.Accumulator accumulator, boolean roundOver, float value) {}
}
