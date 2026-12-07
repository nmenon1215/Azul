package AI;

import ai.djl.Model;
import ai.djl.MalformedModelException;
import ai.djl.inference.Predictor;
import ai.djl.ndarray.NDArray;
import ai.djl.ndarray.NDList;
import ai.djl.ndarray.NDManager;
import ai.djl.ndarray.types.Shape;
import ai.djl.nn.Activation;
import ai.djl.nn.Block;
import ai.djl.nn.SequentialBlock;
import ai.djl.nn.core.Linear;
import ai.djl.training.DefaultTrainingConfig;
import ai.djl.training.GradientCollector;
import ai.djl.training.Trainer;
import ai.djl.training.loss.Loss;
import ai.djl.training.optimizer.Optimizer;
import ai.djl.training.tracker.Tracker;
import ai.djl.translate.Batchifier;
import ai.djl.translate.TranslateException;
import ai.djl.translate.Translator;
import ai.djl.translate.TranslatorContext;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * DJL-backed feed-forward network with policy logits and a value estimate.
 */
public final class AzulPolicyValueNetwork implements AutoCloseable {
  public static final int OUTPUT_SIZE = AzulAction.ACTION_COUNT + 1;
  private static final int HIDDEN_UNITS = 256;
  private static final int BATCH_SIZE = 64;
  private static final String MODEL_NAME = "azul-policy-value";

  private final Model model;
  private Predictor<float[], float[]> predictor;
  private Trainer trainer;
  private float trainerLearningRate;

  public AzulPolicyValueNetwork() {
    model = Model.newInstance(MODEL_NAME);
    model.setBlock(createBlock());
  }

  private AzulPolicyValueNetwork(Path modelDirectory)
      throws IOException, MalformedModelException {
    this();
    try {
      model.load(modelDirectory, MODEL_NAME);
    } catch (IOException | MalformedModelException | RuntimeException | LinkageError exception) {
      model.close();
      throw exception;
    }
  }

  public static AzulPolicyValueNetwork load(Path modelDirectory)
      throws IOException, MalformedModelException {
    return new AzulPolicyValueNetwork(modelDirectory);
  }

  /**
   * Returns 180 action logits followed by a value in the current player's perspective.
   */
  public float[] predict(float[] state) {
    validateState(state);
    try {
      if (predictor == null) {
        predictor = model.newPredictor(new StateTranslator());
      }
      float[] output = predictor.predict(state);
      if (output.length != OUTPUT_SIZE) {
        throw new IllegalStateException("The policy/value model returned an invalid output size");
      }
      output[AzulAction.ACTION_COUNT] = (float) Math.tanh(output[AzulAction.ACTION_COUNT]);
      return output;
    } catch (TranslateException ex) {
      throw new IllegalStateException("Could not run Azul policy/value inference", ex);
    }
  }

  /**
   * Trains the network on search visit probabilities and final game outcomes.
   */
  public void train(List<AzulTrainingExample> examples, int epochs, float learningRate) {
    train(examples, epochs, learningRate, new Random());
  }

  void train(List<AzulTrainingExample> examples, int epochs, float learningRate, Random random) {
    if (examples == null || examples.isEmpty()) {
      throw new IllegalArgumentException("At least one training example is required");
    }
    if (epochs < 1 || !Float.isFinite(learningRate) || learningRate <= 0.0f) {
      throw new IllegalArgumentException("Epochs and learning rate must be positive");
    }
    if (trainer != null && trainerLearningRate != learningRate) {
      throw new IllegalArgumentException("Learning rate cannot change after training starts");
    }

    if (trainer == null) {
      DefaultTrainingConfig config = new DefaultTrainingConfig(new PolicyValueLoss())
          .optOptimizer(Optimizer.adam()
              .optLearningRateTracker(Tracker.fixed(learningRate))
              .build());
      trainer = model.newTrainer(config);
      trainer.getManager().getEngine().setRandomSeed(random.nextInt());
      trainer.initialize(new Shape(1, AzulStateEncoder.INPUT_SIZE));
      trainerLearningRate = learningRate;
    }
    List<AzulTrainingExample> shuffled = new ArrayList<>(examples);
    for (int epoch = 0; epoch < epochs; epoch++) {
      Collections.shuffle(shuffled, random);
      for (int start = 0; start < shuffled.size(); start += BATCH_SIZE) {
        int end = Math.min(start + BATCH_SIZE, shuffled.size());
        trainBatch(shuffled.subList(start, end));
      }
    }
  }

  public void save(Path modelDirectory) throws IOException {
    model.save(modelDirectory, MODEL_NAME);
  }

  @Override
  public void close() {
    if (predictor != null) {
      predictor.close();
    }
    if (trainer != null) {
      trainer.close();
    }
    model.close();
  }

  private void trainBatch(List<AzulTrainingExample> batch) {
    float[][] states = new float[batch.size()][];
    float[][] policies = new float[batch.size()][];
    float[][] mask = new float[batch.size()][AzulAction.ACTION_COUNT];
    float[] values = new float[batch.size()];
    for (int row = 0; row < batch.size(); row++) {
      AzulTrainingExample example = batch.get(row);
      states[row] = example.getState();
      policies[row] = example.getPolicy();
      values[row] = example.getValue();
      boolean[] legalActions = example.getLegalActions();
      for (int action = 0; action < legalActions.length; action++) {
        // A finite sentinel keeps zero-probability terms finite in cross-entropy.
        mask[row][action] = legalActions[action] ? 0.0f : -1.0e9f;
      }
    }

    try (NDManager manager = trainer.getManager().newSubManager()) {
      NDList labels = new NDList(manager.create(policies), manager.create(mask),
          manager.create(values));
      try (GradientCollector collector = trainer.newGradientCollector()) {
        NDList prediction = trainer.forward(new NDList(manager.create(states)));
        collector.backward(trainer.getLoss().evaluate(labels, prediction));
      }
      trainer.step();
    }
  }

  private Block createBlock() {
    SequentialBlock block = new SequentialBlock();
    block.add(Linear.builder().setUnits(HIDDEN_UNITS).build());
    block.add(Activation::relu);
    block.add(Linear.builder().setUnits(HIDDEN_UNITS).build());
    block.add(Activation::relu);
    block.add(Linear.builder().setUnits(OUTPUT_SIZE).build());
    return block;
  }

  private void validateState(float[] state) {
    if (state == null || state.length != AzulStateEncoder.INPUT_SIZE) {
      throw new IllegalArgumentException("State has the wrong feature count");
    }
  }

  private static final class PolicyValueLoss extends Loss {
    PolicyValueLoss() {
      super("Azul policy and value");
    }

    @Override
    public NDArray evaluate(NDList labels, NDList predictions) {
      NDArray output = predictions.singletonOrThrow();
      NDArray logits = output.get(":, :" + AzulAction.ACTION_COUNT);
      NDArray values = output.get(":, " + AzulAction.ACTION_COUNT).tanh();
      NDArray logProbabilities = logits.add(labels.get(1)).logSoftmax(1);
      NDArray policyLoss = labels.get(0).mul(logProbabilities).sum(new int[] {1}).neg();
      NDArray valueLoss = values.sub(labels.get(2)).square();
      return policyLoss.add(valueLoss).mean();
    }
  }

  private static final class StateTranslator implements Translator<float[], float[]> {
    @Override
    public NDList processInput(TranslatorContext context, float[] input) {
      return new NDList(context.getNDManager().create(input));
    }

    @Override
    public float[] processOutput(TranslatorContext context, NDList output) {
      return output.singletonOrThrow().toFloatArray();
    }

    @Override
    public Batchifier getBatchifier() {
      return Batchifier.STACK;
    }
  }
}
