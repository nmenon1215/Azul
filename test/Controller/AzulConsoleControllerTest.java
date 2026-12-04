package Controller;

import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;

/**
 * Regression tests for the terminal Azul controller.
 */
public class AzulConsoleControllerTest {
  @Test
  public void promptsForPlayersAndNamesBeforeShowingTheFirstTurn() {
    StringBuilder output = new StringBuilder();
    AzulConsoleController controller = new AzulConsoleController(
        new StringReader("1\n2\nAlice\nBob\n"), output);

    IOException exception = Assert.assertThrows(IOException.class, controller::playGame);

    Assert.assertEquals("Input ended before the game was complete", exception.getMessage());
    Assert.assertTrue(output.toString().contains("Please enter 2, 3, or 4."));
    Assert.assertTrue(output.toString().contains("Player 1 name:"));
    Assert.assertTrue(output.toString().contains("Player 2 name:"));
    Assert.assertTrue(output.toString().contains("Starting Azul with 2 players."));
    Assert.assertTrue(output.toString().contains("Round 1 - Alice's turn"));
    Assert.assertTrue(output.toString().contains("Your wall:"));
  }
}
