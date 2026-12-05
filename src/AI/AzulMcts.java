package AI;

import Model.AzulModel;
import Model.Group;
import Model.Tile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * PUCT Monte Carlo Tree Search over legal Azul draft-and-placement actions.
 */
public final class AzulMcts {
  private static final double DEFAULT_EXPLORATION = 1.4;
  private final AzulStateEncoder encoder;
  private final Evaluator evaluator;
  private final int simulations;
  private final double exploration;
  private final Random random;

  public AzulMcts(Evaluator evaluator, int simulations, long seed) {
    this(evaluator, simulations, seed, DEFAULT_EXPLORATION);
  }

  public AzulMcts(Evaluator evaluator, int simulations, long seed, double exploration) {
    if (evaluator == null) {
      throw new IllegalArgumentException("An evaluator is required");
    }
    if (simulations < 1 || !Double.isFinite(exploration) || exploration <= 0.0) {
      throw new IllegalArgumentException("Simulations and exploration must be positive");
    }
    this.encoder = new AzulStateEncoder();
    this.evaluator = evaluator;
    this.simulations = simulations;
    this.exploration = exploration;
    this.random = new Random(seed);
  }

  public static Evaluator uniformEvaluator() {
    return state -> new float[AzulPolicyValueNetwork.OUTPUT_SIZE];
  }

  public SearchResult search(AzulModel model) {
    if (model == null || model.isGameOver() || model.isRoundOver()) {
      throw new IllegalArgumentException("Search requires a live state with legal draft actions");
    }
    int rootPlayer = model.getCurrentPlayer();
    Node root = createNode(model.copy(), rootPlayer);
    if (root.edges.isEmpty()) {
      throw new IllegalStateException("The state has no legal draft actions");
    }

    for (int simulation = 0; simulation < simulations; simulation++) {
      runSimulation(root, rootPlayer);
    }

    ActionEdge selected = null;
    Map<AzulAction, Integer> visits = new LinkedHashMap<>();
    int totalVisits = 0;
    for (ActionEdge edge : root.edges) {
      visits.put(edge.action, edge.visits);
      totalVisits += edge.visits;
      if (selected == null || edge.visits > selected.visits
          || (edge.visits == selected.visits && edge.prior > selected.prior)) {
        selected = edge;
      }
    }
    if (selected == null) {
      throw new IllegalStateException("MCTS did not produce a root action");
    }
    Map<AzulAction, Float> distribution = new LinkedHashMap<>();
    for (Map.Entry<AzulAction, Integer> entry : visits.entrySet()) {
      distribution.put(entry.getKey(),
          totalVisits == 0 ? 0.0f : entry.getValue() / (float) totalVisits);
    }
    return new SearchResult(selected.action, visits, distribution);
  }

  private void runSimulation(Node root, int rootPlayer) {
    List<Node> path = new ArrayList<>();
    List<ActionEdge> selectedEdges = new ArrayList<>();
    Node node = root;
    path.add(node);
    double rootValue;

    while (true) {
      ActionEdge edge = selectEdge(node, rootPlayer);
      selectedEdges.add(edge);
      node = successor(node, edge, rootPlayer);
      path.add(node);
      if (node.visits == 0 || node.state.isGameOver()) {
        rootValue = node.value;
        break;
      }
    }

    for (Node visited : path) {
      visited.visits++;
    }
    for (ActionEdge edge : selectedEdges) {
      edge.visits++;
      edge.valueSum += rootValue;
    }
  }

  private Node successor(Node parent, ActionEdge edge, int rootPlayer) {
    if (edge.child != null) {
      return edge.child;
    }
    if (edge.roundEnd == null) {
      AzulModel drafted = parent.state.copy();
      edge.action.apply(drafted);
      if (!drafted.isRoundOver()) {
        edge.child = createNode(drafted, rootPlayer);
        return edge.child;
      }
      edge.roundEnd = drafted;
      edge.refills = new HashMap<>();
    }

    AzulModel nextRound = edge.roundEnd.copyWithRandomSeed(random.nextLong());
    nextRound.finishRound();
    if (nextRound.isGameOver()) {
      edge.child = createNode(nextRound, rootPlayer);
      return edge.child;
    }

    // The factory counts determine the remaining supply for this pre-refill state.
    List<Map<Tile, Integer>> factories = nextRound.getFactories().stream()
        .map(Group::getTiles)
        .toList();
    return edge.refills.computeIfAbsent(factories, outcome -> createNode(nextRound, rootPlayer));
  }

  private Node createNode(AzulModel state, int rootPlayer) {
    Node node = new Node(state);
    if (state.isGameOver()) {
      node.value = terminalValue(state, rootPlayer);
      return node;
    }

    List<AzulAction> legalActions = encoder.legalActions(state);
    if (legalActions.isEmpty()) {
      throw new IllegalStateException("A nonterminal search node has no legal actions");
    }
    float[] output = evaluator.evaluate(encoder.encode(state));
    if (output == null || output.length != AzulPolicyValueNetwork.OUTPUT_SIZE) {
      throw new IllegalStateException("The evaluator returned an invalid policy/value output");
    }
    for (float value : output) {
      if (!Float.isFinite(value)) {
        throw new IllegalStateException("The evaluator returned a non-finite value");
      }
    }
    double[] priors = actionPriors(output, legalActions);
    for (int i = 0; i < legalActions.size(); i++) {
      node.edges.add(new ActionEdge(legalActions.get(i), priors[i]));
    }

    double value = clamp(output[AzulAction.ACTION_COUNT]);
    node.value = state.getCurrentPlayer() == rootPlayer ? value : -value;
    return node;
  }

  private ActionEdge selectEdge(Node node, int rootPlayer) {
    ActionEdge best = null;
    double bestScore = Double.NEGATIVE_INFINITY;
    double rootVisits = Math.sqrt(node.visits + 1.0);
    double perspective = node.state.getCurrentPlayer() == rootPlayer ? 1.0 : -1.0;
    for (ActionEdge edge : node.edges) {
      double q = edge.visits == 0 ? 0.0 : perspective * edge.valueSum / edge.visits;
      double u = exploration * edge.prior * rootVisits / (edge.visits + 1.0);
      double score = q + u;
      if (score > bestScore) {
        bestScore = score;
        best = edge;
      }
    }
    if (best == null) {
      throw new IllegalStateException("Cannot select an action from an empty node");
    }
    return best;
  }

  private double[] actionPriors(float[] output, List<AzulAction> legalActions) {
    double[] priors = new double[legalActions.size()];
    double maximum = Double.NEGATIVE_INFINITY;
    for (AzulAction action : legalActions) {
      float logit = output[action.toIndex()];
      maximum = Math.max(maximum, logit);
    }

    double total = 0.0;
    for (int i = 0; i < legalActions.size(); i++) {
      float logit = output[legalActions.get(i).toIndex()];
      priors[i] = Math.exp(logit - maximum);
      total += priors[i];
    }
    for (int i = 0; i < priors.length; i++) {
      priors[i] /= total;
    }
    return priors;
  }

  private double terminalValue(AzulModel model, int rootPlayer) {
    int opponent = 1 - rootPlayer;
    return Integer.compare(model.getPlayerBoard(rootPlayer).getScore(),
        model.getPlayerBoard(opponent).getScore());
  }

  private double clamp(double value) {
    return Math.max(-1.0, Math.min(1.0, value));
  }

  @FunctionalInterface
  public interface Evaluator {
    float[] evaluate(float[] state);
  }

  public static final class SearchResult {
    private final AzulAction action;
    private final Map<AzulAction, Integer> visitCounts;
    private final Map<AzulAction, Float> visitDistribution;

    SearchResult(
        AzulAction action,
        Map<AzulAction, Integer> visitCounts,
        Map<AzulAction, Float> visitDistribution) {
      this.action = action;
      this.visitCounts = new LinkedHashMap<>(visitCounts);
      this.visitDistribution = new LinkedHashMap<>(visitDistribution);
    }

    public AzulAction getAction() {
      return action;
    }

    public Map<AzulAction, Integer> getVisitCounts() {
      return new LinkedHashMap<>(visitCounts);
    }

    public Map<AzulAction, Float> getVisitDistribution() {
      return new LinkedHashMap<>(visitDistribution);
    }
  }

  private static final class Node {
    private final AzulModel state;
    private final List<ActionEdge> edges = new ArrayList<>();
    private int visits;
    private double value;

    Node(AzulModel state) {
      this.state = state;
    }
  }

  private static final class ActionEdge {
    private final AzulAction action;
    private final double prior;
    private Node child;
    private AzulModel roundEnd;
    private Map<List<Map<Tile, Integer>>, Node> refills;
    private int visits;
    private double valueSum;

    ActionEdge(AzulAction action, double prior) {
      this.action = action;
      this.prior = prior;
    }
  }
}
