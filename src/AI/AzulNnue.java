package AI;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Random;

/** Java value network with an incrementally updated first layer. */
public final class AzulNnue {
  public static final String CHECKPOINT = "azul-nnue.bin";
  private static final int MAGIC = 0x415A4E4E; // AZNN
  private static final int VERSION = 1;
  private static final int PAPER_VERSION = 2;
  private static final int HIDDEN_SIZE = 32;
  private static final float MAX_ESTIMATE = 0.99f;
  private final float[][] weights = new float[AzulNnueFeatures.SIZE][HIDDEN_SIZE];
  private final float[] bias = new float[HIDDEN_SIZE];
  private final float[] output = new float[HIDDEN_SIZE];
  private float outputBias;
  private final AzulPaperNetwork paper;

  private AzulNnue() {
    this(null);
  }

  private AzulNnue(AzulPaperNetwork paper) {
    this.paper = paper;
  }

  AzulPaperNetwork paper() {
    return paper;
  }

  /** Starts with the projection heuristic while the output layer learns a correction. */
  static AzulNnue initialize(long seed) {
    AzulNnue network = new AzulNnue();
    Random random = new Random(seed);
    for (float[] row : network.weights) {
      for (int i = 0; i < HIDDEN_SIZE; i++) {
        row[i] = (random.nextFloat() - 0.5f) * 0.16f;
      }
    }
    Arrays.fill(network.bias, 0.5f);
    return network;
  }

  Accumulator accumulate(AzulNnueFeatures.Position position, Accumulator parent) {
    float[] inputs = position.inputs();
    float[] hidden = parent == null ? bias.clone() : parent.hidden().clone();
    for (int feature = 0; feature < inputs.length; feature++) {
      float previous = parent == null ? 0.0f : parent.inputs()[feature];
      float change = inputs[feature] - previous;
      if (change != 0.0f) {
        float[] row = weights[feature];
        for (int i = 0; i < HIDDEN_SIZE; i++) {
          hidden[i] += change * row[i];
        }
      }
    }
    return new Accumulator(inputs, hidden);
  }

  float estimate(AzulNnueFeatures.Position position, Accumulator accumulator) {
    float logit = position.heuristic() + outputBias;
    for (int i = 0; i < HIDDEN_SIZE; i++) {
      logit += output[i] * activate(accumulator.hidden()[i]);
    }
    return estimateProjection(logit);
  }

  static float estimateProjection(float logit) {
    return MAX_ESTIMATE * (float) Math.tanh(logit);
  }

  double train(AzulNnueFeatures.Position position, float target, float learningRate) {
    Accumulator accumulator = accumulate(position, null);
    float prediction = estimate(position, accumulator);
    float error = prediction - target;
    float tanh = prediction / MAX_ESTIMATE;
    float step = learningRate * error * MAX_ESTIMATE * (1.0f - tanh * tanh);
    float[] hiddenStep = new float[HIDDEN_SIZE];
    for (int i = 0; i < HIDDEN_SIZE; i++) {
      float hidden = accumulator.hidden()[i];
      if (hidden > 0.0f && hidden < 1.0f) {
        hiddenStep[i] = step * output[i];
        bias[i] -= hiddenStep[i];
      }
      output[i] -= step * activate(hidden);
    }
    outputBias -= step;
    for (int feature = 0; feature < weights.length; feature++) {
      float input = position.inputs()[feature];
      if (input != 0.0f) {
        float[] row = weights[feature];
        for (int i = 0; i < HIDDEN_SIZE; i++) {
          row[i] -= input * hiddenStep[i];
        }
      }
    }
    return error * error;
  }

  private static float activate(float value) {
    return Math.max(0.0f, Math.min(1.0f, value));
  }

  void save(Path directory, float residualWeight) throws IOException {
    writeCheckpoint(directory, VERSION, data -> {
      data.writeInt(weights.length);
      data.writeInt(HIDDEN_SIZE);
      for (float[] row : weights) {
        writeFloats(data, row);
      }
      writeFloats(data, bias);
      for (float weight : output) {
        data.writeFloat(residualWeight * weight);
      }
      data.writeFloat(residualWeight * outputBias);
    });
  }

  static void savePaper(Path directory, AzulPaperNetwork network) throws IOException {
    writeCheckpoint(directory, PAPER_VERSION, network::write);
  }

  private static void writeCheckpoint(Path directory, int version, CheckpointWriter writer)
      throws IOException {
    Files.createDirectories(directory);
    Path temporary = Files.createTempFile(directory, "azul-nnue-", ".tmp");
    Path checkpoint = directory.resolve(CHECKPOINT);
    try {
      try (DataOutputStream data = new DataOutputStream(
          new BufferedOutputStream(Files.newOutputStream(temporary)))) {
        data.writeInt(MAGIC);
        data.writeInt(version);
        writer.write(data);
      }
      try {
        Files.move(temporary, checkpoint, StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException exception) {
        Files.move(temporary, checkpoint, StandardCopyOption.REPLACE_EXISTING);
      }
    } finally {
      Files.deleteIfExists(temporary);
    }
  }

  public static AzulNnue load(Path directory) throws IOException {
    try (DataInputStream data = new DataInputStream(
        new BufferedInputStream(Files.newInputStream(directory.resolve(CHECKPOINT))))) {
      if (data.readInt() != MAGIC) {
        throw new IOException("Unsupported Azul NNUE checkpoint format");
      }
      AzulNnue network = switch (data.readInt()) {
        case VERSION -> readLegacy(data);
        case PAPER_VERSION -> new AzulNnue(AzulPaperNetwork.read(data));
        default -> throw new IOException("Unsupported Azul NNUE checkpoint version");
      };
      if (data.read() != -1) {
        throw new IOException("Unexpected data at the end of the Azul NNUE checkpoint");
      }
      return network;
    }
  }

  private static AzulNnue readLegacy(DataInputStream data) throws IOException {
    if (data.readInt() != AzulNnueFeatures.SIZE || data.readInt() != HIDDEN_SIZE) {
      throw new IOException("Unsupported Azul NNUE checkpoint dimensions");
    }
    AzulNnue network = new AzulNnue();
    for (float[] row : network.weights) {
      readFloats(data, row);
    }
    readFloats(data, network.bias);
    readFloats(data, network.output);
    network.outputBias = readFloat(data);
    return network;
  }

  static void writeFloats(DataOutputStream data, float[] values) throws IOException {
    for (float value : values) {
      data.writeFloat(value);
    }
  }

  static void readFloats(DataInputStream data, float[] values) throws IOException {
    for (int i = 0; i < values.length; i++) {
      values[i] = readFloat(data);
    }
  }

  private static float readFloat(DataInputStream data) throws IOException {
    float value = data.readFloat();
    if (!Float.isFinite(value)) {
      throw new IOException("Invalid weight in Azul NNUE checkpoint");
    }
    return value;
  }

  record Accumulator(float[] inputs, float[] hidden) {}

  @FunctionalInterface
  private interface CheckpointWriter {
    void write(DataOutputStream data) throws IOException;
  }
}
