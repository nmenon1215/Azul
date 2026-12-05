package AI;

import Model.AzulModel;
import org.junit.Assume;
import org.junit.Assert;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AzulAgentTest {
  @Rule
  public TemporaryFolder temporaryFolder = new TemporaryFolder();

  @Test
  public void encodesStandardGameIntoFiniteFixedLengthFeatures() {
    AzulModel model = new AzulModel(2, true, 17L);
    float[] state = new AzulStateEncoder().encode(model);

    Assert.assertEquals(AzulStateEncoder.INPUT_SIZE, state.length);
    for (float feature : state) {
      Assert.assertTrue(Float.isFinite(feature));
    }
  }

  @Test
  public void actionIndicesRoundTripAndEnumeratedActionsAreLegal() {
    for (int index = 0; index < AzulAction.ACTION_COUNT; index++) {
      Assert.assertEquals(index, AzulAction.fromIndex(index).toIndex());
    }

    AzulModel model = new AzulModel(2, true, 17L);
    List<AzulAction> actions = new AzulStateEncoder().legalActions(model);
    Set<AzulAction> unique = new HashSet<>(actions);
    Assert.assertFalse(actions.isEmpty());
    Assert.assertEquals(actions.size(), unique.size());
    for (AzulAction action : actions) {
      action.apply(model.copy());
    }
  }

  @Test
  public void mctsReturnsAVisitedLegalActionWithoutChangingTheGame() {
    AzulModel model = new AzulModel(2, true, 27L);
    AzulModel before = model.copy();
    AzulStateEncoder encoder = new AzulStateEncoder();
    List<AzulAction> legal = encoder.legalActions(model);

    AzulMcts.SearchResult result = new AzulMcts(
        AzulMcts.uniformEvaluator(), 8, 11L).search(model);

    Assert.assertTrue(legal.contains(result.getAction()));
    Assert.assertEquals(8, result.getVisitCounts().values().stream()
        .mapToInt(Integer::intValue).sum());
    Assert.assertEquals(encoder.legalActions(before).size(), encoder.legalActions(model).size());
    Assert.assertArrayEquals(encoder.encode(before), encoder.encode(model), 0.0f);
  }

  @Test
  public void searchResamplesRefillsWithoutUsingTheGamesRandomSequence() {
    AzulModel game = new AzulModel(2, true, 27L);
    AzulStateEncoder encoder = new AzulStateEncoder();
    AzulAction lastDraft;
    while (true) {
      List<AzulAction> legal = encoder.legalActions(game);
      AzulAction first = legal.get(0);
      if (legal.stream().allMatch(action ->
          action.getSource() == first.getSource() && action.getTile() == first.getTile())) {
        lastDraft = first;
        break;
      }
      first.apply(game);
    }

    AzulModel differentDrawOrder = game.copyWithRandomSeed(616L);
    Assert.assertArrayEquals(encoder.encode(game), encoder.encode(differentDrawOrder), 0.0f);
    Set<String> refills = new HashSet<>();
    AzulMcts.Evaluator evaluator = state -> {
      if (state[state.length - 1] > 0.05f) {
        refills.add(Arrays.toString(Arrays.copyOf(state, 25)));
      }
      float[] logits = new float[AzulPolicyValueNetwork.OUTPUT_SIZE];
      logits[lastDraft.toIndex()] = 100.0f;
      return logits;
    };

    AzulMcts.SearchResult first = new AzulMcts(evaluator, 8, 91L).search(game);
    Assert.assertEquals(lastDraft, first.getAction());
    Assert.assertTrue("Search should see several possible refills", refills.size() > 1);
    Set<String> firstRefills = Set.copyOf(refills);
    refills.clear();

    AzulMcts.SearchResult second = new AzulMcts(evaluator, 8, 91L).search(differentDrawOrder);
    Assert.assertEquals(first.getVisitCounts(), second.getVisitCounts());
    Assert.assertEquals(firstRefills, refills);
  }

  @Test
  public void selfPlayProducesLegalPolicyTargetsAndBoundedFinalOutcomes() {
    List<AzulTrainingExample> examples = new AzulSelfPlay().playGame(
        AzulMcts.uniformEvaluator(), 1, 91L);

    Assert.assertFalse(examples.isEmpty());
    AzulModel start = new AzulModel(2, true, 91L);
    boolean[] expectedMask = new boolean[AzulAction.ACTION_COUNT];
    for (AzulAction action : new AzulStateEncoder().legalActions(start)) {
      expectedMask[action.toIndex()] = true;
    }
    Assert.assertArrayEquals(expectedMask, examples.get(0).getLegalActions());
    for (AzulTrainingExample example : examples) {
      Assert.assertTrue(example.getValue() >= -1.0f && example.getValue() <= 1.0f);
      float[] policy = example.getPolicy();
      boolean[] legal = example.getLegalActions();
      for (int action = 0; action < policy.length; action++) {
        if (!legal[action]) {
          Assert.assertEquals(0.0f, policy[action], 0.0f);
        }
      }
    }
  }

  @Test
  public void seededTournamentIsReproducible() {
    AzulMcts.Evaluator uniform = AzulMcts.uniformEvaluator();
    AzulTournament tournament = new AzulTournament();
    AzulTournament.MatchResult first = tournament.play(uniform, uniform, 1, 123L);
    AzulTournament.MatchResult second = tournament.play(uniform, uniform, 1, 123L);

    Assert.assertEquals(first.getWinner(), second.getWinner());
    Assert.assertEquals(first.getScoreZero(), second.getScoreZero());
    Assert.assertEquals(first.getScoreOne(), second.getScoreOne());
  }

  @Test
  public void djlCanTrainPredictAndReloadWhenIntegrationIsEnabled() throws Exception {
    Assume.assumeTrue(Boolean.getBoolean("azul.djl.integration"));
    List<AzulTrainingExample> examples = new AzulSelfPlay().playGame(
        AzulMcts.uniformEvaluator(), 3, 91L);
    float[] state = examples.get(0).getState();
    Path modelDirectory = temporaryFolder.newFolder().toPath();
    float[] output;

    try (AzulPolicyValueNetwork network = new AzulPolicyValueNetwork()) {
      network.train(examples, 1, 0.001f);
      output = network.predict(state);
      Assert.assertEquals(AzulPolicyValueNetwork.OUTPUT_SIZE, output.length);
      for (float prediction : output) {
        Assert.assertTrue(Float.isFinite(prediction));
      }
      Assert.assertTrue(Math.abs(output[AzulAction.ACTION_COUNT]) <= 1.0f);
      network.save(modelDirectory);
    }

    try (AzulPolicyValueNetwork loaded = AzulPolicyValueNetwork.load(modelDirectory)) {
      Assert.assertArrayEquals(output, loaded.predict(state), 1.0e-6f);
      AzulModel game = new AzulModel(2, true, 17L);
      AzulMcts.SearchResult result = new AzulMcts(loaded::predict, 2, 19L).search(game);
      Assert.assertTrue(new AzulStateEncoder().legalActions(game).contains(result.getAction()));
    }
  }
}
