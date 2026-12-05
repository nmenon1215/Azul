package AI;

import java.util.Arrays;

/**
 * One self-play state, search policy target, and final outcome.
 */
public final class AzulTrainingExample {
  private final float[] state;
  private final float[] policy;
  private final boolean[] legalActions;
  private final float value;

  public AzulTrainingExample(float[] state, float[] policy, float value) {
    this(state, policy, allActionsLegal(), value);
  }

  public AzulTrainingExample(
      float[] state, float[] policy, boolean[] legalActions, float value) {
    if (state == null || state.length != AzulStateEncoder.INPUT_SIZE) {
      throw new IllegalArgumentException("State has the wrong feature count");
    }
    if (policy == null || policy.length != AzulAction.ACTION_COUNT) {
      throw new IllegalArgumentException("Policy has the wrong action count");
    }
    if (legalActions == null || legalActions.length != AzulAction.ACTION_COUNT) {
      throw new IllegalArgumentException("Legal action mask has the wrong action count");
    }
    if (!Float.isFinite(value) || value < -1.0f || value > 1.0f) {
      throw new IllegalArgumentException("Value must be between -1 and 1");
    }
    for (float feature : state) {
      if (!Float.isFinite(feature)) {
        throw new IllegalArgumentException("State features must be finite");
      }
    }
    float policyTotal = 0.0f;
    for (int action = 0; action < policy.length; action++) {
      float probability = policy[action];
      if (!Float.isFinite(probability) || probability < 0.0f) {
        throw new IllegalArgumentException("Policy probabilities must be finite and nonnegative");
      }
      if (probability > 0.0f && !legalActions[action]) {
        throw new IllegalArgumentException("Policy assigns probability to an illegal action");
      }
      policyTotal += probability;
    }
    if (Math.abs(policyTotal - 1.0f) > 1.0e-3f) {
      throw new IllegalArgumentException("Policy probabilities must sum to one");
    }
    this.state = state.clone();
    this.policy = policy.clone();
    this.legalActions = legalActions.clone();
    this.value = value;
  }

  public float[] getState() {
    return state.clone();
  }

  public float[] getPolicy() {
    return policy.clone();
  }

  public boolean[] getLegalActions() {
    return legalActions.clone();
  }

  private static boolean[] allActionsLegal() {
    boolean[] legalActions = new boolean[AzulAction.ACTION_COUNT];
    Arrays.fill(legalActions, true);
    return legalActions;
  }

  public float getValue() {
    return value;
  }
}
