package AI;

import Model.AzulModel;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Generates fresh self-play games, fits candidates, and selects checkpoints by paired duels. */
final class AzulPaperTrainer {
  private static final int INITIAL_PAIRS = 10;
  private static final int SCREENING_PAIRS = 4;
  private static final int PLAYOFF_PAIRS = 6;
  private static final int FINAL_PAIRS = 10;
  private static final int EPOCHS = 8;
  private static final int EARLY_EPOCHS = 4;
  private static final int BATCH_SIZE = 256;
  private static final float EXPLORATION = 0.08f;
  private static final Comparator<Candidate> BY_LOSS = Comparator.comparingDouble(Candidate::loss);
  private final AzulStateEncoder encoder = new AzulStateEncoder();

  void train(Path directory, Path existingModels, int rounds, int gamesPerRound, int depth,
      long seed, AzulPaperNetwork.Architecture architecture) throws IOException {
    train(directory, existingModels, rounds, gamesPerRound, AzulSearchDepth.fixed(depth), seed,
        architecture);
  }

  void train(Path directory, Path existingModels, int rounds, int gamesPerRound, AzulSearchDepth depth,
      long seed, AzulPaperNetwork.Architecture architecture) throws IOException {
    if (rounds < 1 || gamesPerRound < 2) {
      throw new IllegalArgumentException("Use positive rounds and at least two games per round");
    }
    Files.createDirectories(directory);
    try (var entries = Files.list(directory)) {
      if (entries.findAny().isPresent()) {
        throw new IOException("Choose a new or empty training directory: " + directory);
      }
    }
    try (BufferedWriter report = Files.newBufferedWriter(directory.resolve("training.log"),
        StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
      log(report, "Paper NNUE %s | rounds %d | games per round %d | depth %s | seed %d",
          architecture.name().toLowerCase(Locale.ROOT), rounds, gamesPerRound, depth, seed);
      AzulAlphaBeta teacher = AzulAlphaBeta.forPaperProjection(depth);
      benchmarkStart(teacher, existingModels, depth, seed, report);

      List<Candidate> roundWinners = new ArrayList<>();
      long nextSeed = seed + 2L * INITIAL_PAIRS;
      AzulPaperNetwork network = AzulPaperNetwork.initialize(architecture, seed);
      for (int round = 1; round <= rounds; round++) {
        long dataSeed = nextSeed;
        nextSeed += gamesPerRound;
        log(report, "Round %d/%d | generating %d self-play games from seed %d",
            round, rounds, gamesPerRound, dataSeed);
        Dataset dataset = selfPlay(teacher, gamesPerRound, dataSeed);
        log(report, "Round %d | %d training positions | %d validation positions",
            round, dataset.training().size(), dataset.validation().size());
        List<Candidate> shortlist = fit(network, dataset, dataSeed, round, report);
        Candidate winner = selectRoundWinner(shortlist, teacher, depth, nextSeed, report);
        nextSeed += SCREENING_PAIRS + PLAYOFF_PAIRS;
        roundWinners.add(winner);
        log(report, "Selected %s | validation MSE %.5f", winner.name(), winner.loss());
        AzulNnue.savePaper(directory, winner.network());
        teacher = AzulAlphaBeta.forPaper(winner.network(), depth);
        network = winner.network().copy();
      }
      Candidate best = selectAcrossRounds(roundWinners, depth, nextSeed, report);
      AzulNnue.savePaper(directory, best.network());
      log(report, "Saved %s from %s | validation MSE %.5f | next unused game seed %d",
          AzulNnue.CHECKPOINT, best.name(), best.loss(), nextSeed + FINAL_PAIRS);
    }
  }

  private static void benchmarkStart(AzulAlphaBeta teacher, Path models, AzulSearchDepth depth, long seed,
      BufferedWriter report) throws IOException {
    for (String name : List.of("nnue", "my-nnue")) {
      Path checkpoint = models.resolve(name);
      if (Files.isRegularFile(checkpoint.resolve(AzulNnue.CHECKPOINT))) {
        log(report, "Starting benchmark vs %s | first seed %d", name, seed);
        AzulAlphaBeta opponent = new AzulAlphaBeta(AzulNnue.load(checkpoint), depth);
        duel(teacher, opponent, "starting projection", name, INITIAL_PAIRS, seed, report);
      } else {
        log(report, "Starting benchmark skipped | checkpoint missing at %s", checkpoint);
      }
      seed += INITIAL_PAIRS;
    }
  }

  private Dataset selfPlay(AzulAlphaBeta teacher, int games, long seed) {
    int validationGames = Math.max(1, (int) Math.round(games / 10.0));
    List<Example> training = new ArrayList<>();
    List<Example> validation = new ArrayList<>();
    for (int game = 0; game < games; game++) {
      List<Example> destination = game < games - validationGames ? training : validation;
      destination.addAll(play(teacher, seed + game));
      if ((game + 1) % 32 == 0 && game + 1 < games) {
        System.out.printf("Generated %d/%d self-play games%n", game + 1, games);
      }
    }
    return new Dataset(training, validation);
  }

  private List<Example> play(AzulAlphaBeta teacher, long seed) {
    AzulModel game = new AzulModel(2, true, seed);
    Random exploration = new Random(seed ^ 0xD1B54A32D192ED03L);
    List<AzulPaperFeatures.Position> positions = new ArrayList<>();
    while (!game.isGameOver()) {
      positions.add(AzulPaperFeatures.encode(game, 0));
      positions.add(AzulPaperFeatures.encode(game, 1));
      AzulAction action;
      if (exploration.nextFloat() < EXPLORATION) {
        List<AzulAction> legal = encoder.legalActions(game);
        action = legal.get(exploration.nextInt(legal.size()));
      } else {
        action = teacher.chooseMove(game);
      }
      action.apply(game);
      if (game.isRoundOver()) {
        game.finishRound();
      }
    }
    AzulGameResult result = AzulGameResult.from(game, 0);
    float target = 0.5f * (result.outcome() + (float) Math.tanh(result.points() / 24.0));
    List<Example> examples = new ArrayList<>(positions.size());
    for (int i = 0; i < positions.size(); i += 2) {
      examples.add(new Example(positions.get(i), target));
      examples.add(new Example(positions.get(i + 1), -target));
    }
    return examples;
  }

  private static List<Candidate> fit(AzulPaperNetwork network, Dataset dataset, long seed,
      int round, BufferedWriter report) throws IOException {
    AzulPaperNetwork.Optimizer optimizer = network.new Optimizer();
    Random shuffle = new Random(seed ^ 0x9E3779B97F4A7C15L);
    List<Candidate> candidates = new ArrayList<>();
    for (int epoch = 1; epoch <= EPOCHS; epoch++) {
      Collections.shuffle(dataset.training(), shuffle);
      float rate = epoch <= EARLY_EPOCHS ? 0.001f : 0.0003f;
      int batched = 0;
      for (Example example : dataset.training()) {
        optimizer.addExample(example.position(), example.target());
        if (++batched == BATCH_SIZE) {
          optimizer.step(rate);
          batched = 0;
        }
      }
      optimizer.step(rate);
      double loss = validationLoss(network, dataset.validation());
      log(report, "Round %d epoch %d | validation MSE %.5f", round, epoch, loss);
      candidates.add(new Candidate(round, epoch, loss, network.copy()));
    }
    Candidate early = candidates.subList(0, EARLY_EPOCHS).stream().min(BY_LOSS).orElseThrow();
    List<Candidate> shortlist = new ArrayList<>(List.of(early));
    candidates.stream().filter(candidate -> candidate != early).sorted(BY_LOSS).limit(3)
        .forEachOrdered(shortlist::add);
    return shortlist;
  }

  private static double validationLoss(AzulPaperNetwork network, List<Example> examples)
      throws IOException {
    double sum = 0.0;
    for (Example example : examples) {
      double error = network.estimate(network.accumulate(example.position(), null)) - example.target();
      sum += error * error;
    }
    double loss = sum / examples.size();
    if (!Double.isFinite(loss)) {
      throw new IOException("Paper NNUE validation loss became non-finite");
    }
    return loss;
  }

  private static Candidate selectRoundWinner(List<Candidate> shortlist, AzulAlphaBeta teacher,
      AzulSearchDepth depth, long seed, BufferedWriter report) throws IOException {
    log(report, "Checkpoint screening | first seed %d", seed);
    List<Screening> scores = new ArrayList<>();
    for (Candidate candidate : shortlist) {
      AzulAlphaBeta search = AzulAlphaBeta.forPaper(candidate.network(), depth);
      AzulTournament.DuelResult result = duel(search, teacher, candidate.name(), "teacher",
          SCREENING_PAIRS, seed, report);
      scores.add(new Screening(candidate, search, result.aPoints()));
    }
    scores.sort(Comparator.comparingLong(Screening::points).reversed()
        .thenComparing(entry -> entry.candidate(), BY_LOSS));
    Screening first = scores.get(0);
    Screening second = scores.get(1);
    long playoffSeed = seed + SCREENING_PAIRS;
    log(report, "Checkpoint playoff | first seed %d", playoffSeed);
    AzulTournament.DuelResult firstBenchmark = duel(first.search(), teacher,
        first.candidate().name(), "teacher", PLAYOFF_PAIRS, playoffSeed, report);
    AzulTournament.DuelResult secondBenchmark = duel(second.search(), teacher,
        second.candidate().name(), "teacher", PLAYOFF_PAIRS, playoffSeed, report);
    AzulTournament.DuelResult headToHead = duel(first.search(), second.search(),
        first.candidate().name(), second.candidate().name(), PLAYOFF_PAIRS, playoffSeed, report);
    long firstPoints = firstBenchmark.aPoints() + headToHead.aPoints();
    long secondPoints = secondBenchmark.aPoints() + headToHead.bPoints();
    if (firstPoints == secondPoints) {
      return BY_LOSS.compare(first.candidate(), second.candidate()) <= 0
          ? first.candidate() : second.candidate();
    }
    return firstPoints > secondPoints ? first.candidate() : second.candidate();
  }

  private static Candidate selectAcrossRounds(List<Candidate> winners, AzulSearchDepth depth, long seed,
      BufferedWriter report) throws IOException {
    if (winners.size() == 1) {
      return winners.get(0);
    }
    log(report, "Round winners tournament | first seed %d", seed);
    List<AzulAlphaBeta> searches = winners.stream()
        .map(candidate -> AzulAlphaBeta.forPaper(candidate.network(), depth)).toList();
    long[] points = new long[winners.size()];
    for (int i = 0; i < winners.size(); i++) {
      for (int j = i + 1; j < winners.size(); j++) {
        AzulTournament.DuelResult result = duel(searches.get(i), searches.get(j), winners.get(i).name(),
            winners.get(j).name(), FINAL_PAIRS, seed, report);
        points[i] += result.aPoints();
        points[j] += result.bPoints();
      }
    }
    int best = 0;
    for (int i = 0; i < winners.size(); i++) {
      if (points[i] > points[best]) {
        best = i;
      }
      log(report, "%s | round winners tournament points %.1f", winners.get(i).name(), points[i] / 2.0);
    }
    return winners.get(best);
  }

  private static AzulTournament.DuelResult duel(AzulAlphaBeta first, AzulAlphaBeta second,
      String firstName, String secondName, int pairs, long seed, BufferedWriter report) throws IOException {
    AzulTournament.DuelResult result = AzulTournament.duel(first, second, pairs, seed);
    log(report, "%s", result.describe(firstName, secondName));
    return result;
  }

  private static void log(BufferedWriter report, String format, Object... arguments) throws IOException {
    String line = String.format(Locale.ROOT, format, arguments);
    System.out.println(line);
    report.write(line);
    report.newLine();
    report.flush();
  }

  private record Example(AzulPaperFeatures.Position position, float target) {}

  private record Dataset(List<Example> training, List<Example> validation) {}

  private record Screening(Candidate candidate, AzulAlphaBeta search, long points) {}

  private record Candidate(int round, int epoch, double loss, AzulPaperNetwork network) {
    String name() {
      return "round " + round + " epoch " + epoch;
    }
  }
}
