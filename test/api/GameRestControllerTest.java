package api;

import org.junit.Test;
import org.junit.runner.RunWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@RunWith(SpringRunner.class)
@SpringBootTest
@AutoConfigureMockMvc
public class GameRestControllerTest {
  @Autowired
  private MockMvc mockMvc;

  @Test
  public void listsCheckpointsAndStartsAnAiGameWithOneHumanName() throws Exception {
    mockMvc.perform(get("/api/game/ai-models"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].id",
            hasItems("uniform", "azul", "azul-1000", "azul-200batches", "quick")));

    mockMvc.perform(post("/api/game")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"playerNames\":[\"Alice\"],\"opponentModel\":\"uniform\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.currentPlayerName").value("Alice"))
        .andExpect(jsonPath("$.players[1].aiModel").value("uniform"));

    mockMvc.perform(post("/api/game")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"playerNames\":[\"Alice\"],\"opponentModel\":\"../models/azul\"}"))
        .andExpect(status().isBadRequest());

    mockMvc.perform(post("/api/game")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"playerNames\":[\"Alice\"],\"opponentModel\":\"uniform\",\"simpleBoard\":false}"))
        .andExpect(status().isBadRequest());

    mockMvc.perform(get("/api/game"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.players[1].aiModel").value("uniform"));
  }

  @Test
  public void createsGameAndReportsPlayerNames() throws Exception {
    mockMvc.perform(post("/api/game")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"playerNames\":[\"Alice\",\"Bob\"],\"simpleBoard\":false,"
                + "\"manualFactorySetup\":true}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.currentPlayerName").value("Alice"))
        .andExpect(jsonPath("$.simpleBoard").value(false))
        .andExpect(jsonPath("$.manualFactorySetup").value(true))
        .andExpect(jsonPath("$.awaitingFactorySetup").value(true))
        .andExpect(jsonPath("$.numFactories").value(5));

    mockMvc.perform(get("/api/game"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.players[1].name").value("Bob"));
  }

  @Test
  public void returnsClientErrorsForInvalidAndIllegalActions() throws Exception {
    mockMvc.perform(post("/api/game")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"playerNames\":[\"Alice\",\"Bob\"]}"))
        .andExpect(status().isCreated());

    mockMvc.perform(post("/api/game")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"playerNames\":[\"Alice\"]}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").exists());

    mockMvc.perform(post("/api/game/actions/factory")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"factoryIndex\":999,\"tile\":\"BLUE\",\"patternLineIndex\":-1}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").exists());

    mockMvc.perform(post("/api/game/actions/finish-round"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").exists());

    mockMvc.perform(post("/api/game/actions/undo"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.message").value("There is no game action to undo"));
  }
}
