package AI;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Random;

/** Three ReLU layers and a tanh value, with an incrementally updated sparse first layer. */
final class AzulPaperNetwork {
  private final Architecture architecture;
  private final Layer[] layers;

  enum Architecture {
    BASELINE(128, 16, 16),
    WIDE(128, 32, 16),
    COMPACT(64, 32, 16);

    private final int[] widths;

    Architecture(int first, int second, int third) {
      widths = new int[] {AzulPaperFeatures.SIZE, first, second, third, 1};
    }

    static Architecture parse(String value) {
      return valueOf(value.toUpperCase(Locale.ROOT));
    }
  }

  private AzulPaperNetwork(Architecture architecture) {
    this.architecture = architecture;
    int[] widths = architecture.widths;
    layers = new Layer[widths.length - 1];
    for (int i = 0; i < layers.length; i++) {
      layers[i] = new Layer(new float[widths[i]][widths[i + 1]], new float[widths[i + 1]]);
    }
  }

  static AzulPaperNetwork initialize(Architecture architecture, long seed) {
    AzulPaperNetwork network = new AzulPaperNetwork(architecture);
    Random random = new Random(seed);
    for (Layer layer : network.layers) {
      // Xavier uniform initialization keeps the initial tanh output away from saturation.
      float bound = (float) Math.sqrt(6.0 / (layer.weights().length + layer.bias().length));
      for (float[] row : layer.weights()) {
        for (int i = 0; i < row.length; i++) {
          row[i] = (2.0f * random.nextFloat() - 1.0f) * bound;
        }
      }
    }
    return network;
  }

  AzulPaperNetwork copy() {
    AzulPaperNetwork copy = new AzulPaperNetwork(architecture);
    for (int i = 0; i < layers.length; i++) {
      Layer source = layers[i];
      Layer target = copy.layers[i];
      System.arraycopy(source.bias(), 0, target.bias(), 0, source.bias().length);
      for (int row = 0; row < source.weights().length; row++) {
        System.arraycopy(source.weights()[row], 0, target.weights()[row], 0, source.bias().length);
      }
    }
    return copy;
  }

  Accumulator accumulate(AzulPaperFeatures.Position position, Accumulator parent) {
    Layer first = layers[0];
    float[] hidden = parent == null ? first.bias().clone() : parent.hidden().clone();
    int[] indices = position.indices();
    float[] values = position.values();
    if (parent == null) {
      for (int i = 0; i < indices.length; i++) {
        addScaled(hidden, first.weights()[indices[i]], values[i]);
      }
    } else {
      updateFirstLayer(first, parent.position(), position, hidden);
    }
    return new Accumulator(position, hidden);
  }

  private static void updateFirstLayer(Layer layer, AzulPaperFeatures.Position previous,
      AzulPaperFeatures.Position position, float[] hidden) {
    int oldIndex = 0;
    int newIndex = 0;
    while (oldIndex < previous.indices().length || newIndex < position.indices().length) {
      int oldFeature = oldIndex < previous.indices().length
          ? previous.indices()[oldIndex] : Integer.MAX_VALUE;
      int newFeature = newIndex < position.indices().length
          ? position.indices()[newIndex] : Integer.MAX_VALUE;
      int feature = Math.min(oldFeature, newFeature);
      float before = oldFeature == feature ? previous.values()[oldIndex++] : 0.0f;
      float after = newFeature == feature ? position.values()[newIndex++] : 0.0f;
      if (after != before) {
        addScaled(hidden, layer.weights()[feature], after - before);
      }
    }
  }

  float estimate(Accumulator accumulator) {
    float[] values = accumulator.hidden();
    for (int i = 1; i < layers.length; i++) {
      values = forward(layers[i], values);
    }
    return (float) Math.tanh(values[0]);
  }

  private static float[] forward(Layer layer, float[] inputs) {
    float[] values = layer.bias().clone();
    for (int i = 0; i < inputs.length; i++) {
      if (inputs[i] > 0.0f) {
        addScaled(values, layer.weights()[i], inputs[i]);
      }
    }
    return values;
  }

  private static void addScaled(float[] target, float[] source, float scale) {
    for (int i = 0; i < target.length; i++) {
      target[i] += source[i] * scale;
    }
  }

  void write(DataOutputStream data) throws IOException {
    data.writeUTF(architecture.name());
    data.writeInt(AzulPaperFeatures.SIZE);
    for (Layer layer : layers) {
      for (float[] row : layer.weights()) {
        AzulNnue.writeFloats(data, row);
      }
      AzulNnue.writeFloats(data, layer.bias());
    }
  }

  static AzulPaperNetwork read(DataInputStream data) throws IOException {
    Architecture architecture;
    try {
      architecture = Architecture.valueOf(data.readUTF());
    } catch (IllegalArgumentException exception) {
      throw new IOException("Unsupported Azul paper NNUE architecture", exception);
    }
    if (data.readInt() != AzulPaperFeatures.SIZE) {
      throw new IOException("Unsupported Azul paper NNUE feature count");
    }
    AzulPaperNetwork network = new AzulPaperNetwork(architecture);
    for (Layer layer : network.layers) {
      for (float[] row : layer.weights()) {
        AzulNnue.readFloats(data, row);
      }
      AzulNnue.readFloats(data, layer.bias());
    }
    return network;
  }

  final class Optimizer {
    private static final float BETA_1 = 0.9f;
    private static final float BETA_2 = 0.999f;
    private final Layer[] gradients = new AzulPaperNetwork(architecture).layers;
    private final Layer[] firstMoments = new AzulPaperNetwork(architecture).layers;
    private final Layer[] secondMoments = new AzulPaperNetwork(architecture).layers;
    private int batchSize;
    private double beta1Power = 1.0;
    private double beta2Power = 1.0;

    void addExample(AzulPaperFeatures.Position position, float target) {
      float[][] values = new float[layers.length][];
      values[0] = accumulate(position, null).hidden();
      for (int i = 1; i < layers.length; i++) {
        values[i] = forward(layers[i], values[i - 1]);
      }
      float prediction = (float) Math.tanh(values[layers.length - 1][0]);
      float[] delta = {2.0f * (prediction - target) * (1.0f - prediction * prediction)};
      for (int i = layers.length - 1; i > 0; i--) {
        addScaled(gradients[i].bias(), delta, 1.0f);
        float[] input = values[i - 1];
        float[] previousDelta = new float[input.length];
        for (int j = 0; j < input.length; j++) {
          if (input[j] > 0.0f) {
            addScaled(gradients[i].weights()[j], delta, input[j]);
            for (int k = 0; k < delta.length; k++) {
              previousDelta[j] += delta[k] * layers[i].weights()[j][k];
            }
          }
        }
        delta = previousDelta;
      }
      addScaled(gradients[0].bias(), delta, 1.0f);
      for (int i = 0; i < position.indices().length; i++) {
        addScaled(gradients[0].weights()[position.indices()[i]], delta, position.values()[i]);
      }
      batchSize++;
    }

    void step(float learningRate) {
      if (batchSize == 0) {
        return;
      }
      beta1Power *= BETA_1;
      beta2Power *= BETA_2;
      float firstCorrection = (float) (1.0 - beta1Power);
      float secondCorrection = (float) (1.0 - beta2Power);
      for (int i = 0; i < layers.length; i++) {
        update(layers[i].bias(), gradients[i].bias(), firstMoments[i].bias(),
            secondMoments[i].bias(), learningRate, firstCorrection, secondCorrection);
        for (int j = 0; j < layers[i].weights().length; j++) {
          update(layers[i].weights()[j], gradients[i].weights()[j], firstMoments[i].weights()[j],
              secondMoments[i].weights()[j], learningRate, firstCorrection, secondCorrection);
        }
      }
      batchSize = 0;
    }

    private void update(float[] weights, float[] gradient, float[] firstMoment,
        float[] secondMoment, float rate, float firstCorrection, float secondCorrection) {
      for (int i = 0; i < weights.length; i++) {
        float average = gradient[i] / batchSize;
        firstMoment[i] = BETA_1 * firstMoment[i] + (1.0f - BETA_1) * average;
        secondMoment[i] = BETA_2 * secondMoment[i] + (1.0f - BETA_2) * average * average;
        double denominator = Math.sqrt(secondMoment[i] / secondCorrection) + 1.0e-8;
        weights[i] -= (float) ((rate / firstCorrection) * firstMoment[i] / denominator);
        gradient[i] = 0.0f;
      }
    }
  }

  record Accumulator(AzulPaperFeatures.Position position, float[] hidden) {}

  private record Layer(float[][] weights, float[] bias) {}
}
