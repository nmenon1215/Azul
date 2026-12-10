package AI;

/** Search horizon for NNUE. A depth of zero represents the exact current round. */
public record AzulSearchDepth(int drafts) {
  public static final AzulSearchDepth ROUND = new AzulSearchDepth(0);

  public AzulSearchDepth {
    if (drafts < 0) {
      throw new IllegalArgumentException("Search depth must be positive or round");
    }
  }

  public static AzulSearchDepth fixed(int drafts) {
    if (drafts < 1) {
      throw new IllegalArgumentException("A positive search depth is required");
    }
    return new AzulSearchDepth(drafts);
  }

  static AzulSearchDepth parse(String argument) {
    if ("round".equals(argument)) {
      return ROUND;
    }
    try {
      return fixed(Integer.parseInt(argument));
    } catch (IllegalArgumentException exception) {
      throw new IllegalArgumentException("Search depth must be a positive integer or round", exception);
    }
  }

  public boolean exactRound() {
    return drafts == 0;
  }

  @Override
  public String toString() {
    return exactRound() ? "round" : Integer.toString(drafts);
  }
}
