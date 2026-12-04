package Controller;

import org.junit.Assert;
import org.junit.Test;

import Model.AzulModel;
import Model.Board;
import Model.Group;
import Model.ROAzulModel;
import Model.Tile;

import java.util.List;
import java.util.Map;

/**
 * Regression tests for the Azul controller.
 */
public class AzulControllerTest {
  @Test
  public void exposesOnlyTheReadOnlyModelView() {
    AzulModel model = new AzulModel(2, true, 5L);
    AzulController controller = new AzulController(model);
    ROAzulModel view = controller.getModel();
    Assert.assertEquals("read-only model player count", 2, view.getNumPlayers());
    Assert.assertEquals("read-only model factory count", 5, view.getNumFactories());
    Assert.assertThrows(IllegalArgumentException.class, () -> new AzulController(null));
  }

  @Test
  public void rejectsWrongTurnsWithoutChangingTheModel() {
    AzulModel model = new AzulModel(2, true, 7L);
    AzulController controller = new AzulController(model);
    Map<Tile, Integer> before = model.getFactories().get(0).getTiles();
    Tile tile = firstColorWithTiles(before);

    Assert.assertThrows(IllegalStateException.class,
        () -> controller.takeFromFactory(1, 0, tile, Board.FLOOR_LINE));
    Assert.assertEquals("wrong-turn attempt leaves factory unchanged",
        total(before), total(model.getFactories().get(0).getTiles()));

    controller.takeFromFactory(0, 0, tile, Board.FLOOR_LINE);
    Assert.assertEquals("turn advances after an accepted action", 1, model.getCurrentPlayer());
    Assert.assertThrows(IllegalStateException.class,
        () -> controller.takeFromFactory(0, 1, tile, Board.FLOOR_LINE));
  }

  @Test
  public void controlsRoundResolution() {
    AzulModel model = new AzulModel(2, true, 11L);
    AzulController controller = new AzulController(model);
    Assert.assertThrows(IllegalStateException.class, controller::finishRound);

    drainRound(controller);
    Assert.assertTrue("drafting ends the round", model.isRoundOver());
    controller.finishRound();
    Assert.assertEquals("controller starts the next round", 2, model.getRoundNumber());
    Assert.assertFalse("round resolution continues the game", model.isGameOver());
  }

  @Test
  public void forwardsComplicatedBoardPlacements() {
    AzulModel model = new AzulModel(2, false, 13L);
    AzulController controller = new AzulController(model);
    Map<Tile, Integer> firstFactory = model.getFactories().get(0).getTiles();
    Tile tile = firstColorWithTiles(firstFactory);
    controller.takeFromFactory(0, 0, tile, 0);
    Assert.assertThrows(IllegalStateException.class,
        () -> controller.setWallPlacement(0, 0, 0, 0));

    drainRound(controller);
    controller.setWallPlacement(0, 0, 0, 0);
    controller.finishRound();
    Assert.assertEquals("controller forwards chosen complicated-board cell",
        tile, model.getPlayerBoard(0).getWall()[0][0]);
  }

  private static void drainRound(AzulController controller) {
    ROAzulModel model = controller.getModel();
    while (!model.isRoundOver()) {
      List<Group> factories = model.getFactories();
      boolean drafted = false;
      for (int factory = 0; factory < factories.size(); factory++) {
        Map<Tile, Integer> counts = factories.get(factory).getTiles();
        if (total(counts) > 0) {
          controller.takeFromFactory(model.getCurrentPlayer(), factory,
              firstColorWithTiles(counts), Board.FLOOR_LINE);
          drafted = true;
          break;
        }
      }
      if (!drafted) {
        controller.takeFromCenter(model.getCurrentPlayer(),
            firstColorWithTiles(model.getCenter()), Board.FLOOR_LINE);
      }
    }
  }

  private static Tile firstColorWithTiles(Map<Tile, Integer> counts) {
    for (Tile tile : new Tile[] {Tile.BLUE, Tile.YELLOW, Tile.RED, Tile.BLACK, Tile.ICE}) {
      if (counts.getOrDefault(tile, 0) > 0) {
        return tile;
      }
    }
    throw new AssertionError("Expected at least one colored tile");
  }

  private static int total(Map<Tile, Integer> counts) {
    int total = 0;
    for (Integer count : counts.values()) {
      total += count;
    }
    return total;
  }

}
