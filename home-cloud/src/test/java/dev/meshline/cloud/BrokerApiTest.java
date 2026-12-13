package dev.meshline.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import dev.meshline.cloud.agent.CloudAgent;
import dev.meshline.cloud.domain.BrokerRepository;
import dev.meshline.cloud.domain.IdempotencyRepository;
import dev.meshline.cloud.domain.IncidentRepository;
import dev.meshline.cloud.domain.MeshRepository;
import dev.meshline.cloud.domain.OperationRepository;
import dev.meshline.cloud.domain.QueueRepository;
import dev.meshline.cloud.domain.SequenceRepository;
import dev.meshline.cloud.runtime.RuntimeRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BrokerApiTest {
    @Autowired MockMvc mvc;
    @Autowired CloudAgent agent;
    @Autowired RuntimeRegistry runtimes;
    @Autowired MeshRepository meshes;
    @Autowired BrokerRepository brokers;
    @Autowired QueueRepository queues;
    @Autowired OperationRepository operations;
    @Autowired IncidentRepository incidents;
    @Autowired IdempotencyRepository idempotency;
    @Autowired SequenceRepository sequences;

    @AfterEach
    void clean() {
        idempotency.deleteAll();
        incidents.deleteAll();
        operations.deleteAll();
        queues.deleteAll();
        brokers.deleteAll();
        meshes.deleteAll();
        sequences.deleteAll();
        runtimes.clear();
    }

    @Test
    void createIsIdempotentAndADifferentBodyConflicts() throws Exception {
        String meshId = createMesh("payments-prod");
        String body = """
                {"meshId":"%s","name":"auth-new","provider":"aws","region":"ca-central-1","plan":"developer"}
                """.formatted(meshId);
        MvcResult first = mvc.perform(post("/api/v1/brokers")
                        .header("Idempotency-Key", "prov-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.kind").value("PROVISION"))
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andReturn();
        String operationId = json(first).get("id").asText();

        mvc.perform(post("/api/v1/brokers")
                        .header("Idempotency-Key", "prov-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(operationId));
        assertEquals(1, brokers.count());

        String other = body.replace("auth-new", "ledger-new");
        mvc.perform(post("/api/v1/brokers")
                        .header("Idempotency-Key", "prov-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(other))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:meshline:problem:idempotency-mismatch"));
        assertEquals(1, brokers.count());
    }

    @Test
    void agentBringsABrokerOnlineAndDrainRejectsTraffic() throws Exception {
        String meshId = createMesh("payments-prod");
        String brokerId = provision(meshId, "auth-ca");
        mvc.perform(get("/api/v1/brokers/" + brokerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.actualState").value("PROVISIONING"));

        agent.tick();
        agent.tick();
        agent.tick();

        mvc.perform(get("/api/v1/brokers/" + brokerId))
                .andExpect(jsonPath("$.actualState").value("RUNNING"))
                .andExpect(jsonPath("$.placementResourceId").value("aws:ca-central-1:auth-ca"))
                .andExpect(jsonPath("$.placementManifest").exists());

        mvc.perform(post("/api/v1/brokers/" + brokerId + "/queues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"auth.decision\",\"maxDeliveries\":3,\"filter\":\"payments/cards/>\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(0));

        mvc.perform(post("/api/v1/brokers/" + brokerId + "/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topic\":\"payments/cards/auth\",\"payload\":\"{\\\"authorizationId\\\":\\\"auth_7f3a\\\"}\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveredTo").value(1))
                .andExpect(jsonPath("$.duplicate").value(false));

        mvc.perform(post("/api/v1/brokers/" + brokerId + "/drain")
                        .header("Idempotency-Key", "drain-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted());
        agent.tick();
        agent.tick();
        agent.tick();

        mvc.perform(get("/api/v1/brokers/" + brokerId))
                .andExpect(jsonPath("$.actualState").value("DRAINED"));
        mvc.perform(post("/api/v1/brokers/" + brokerId + "/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topic\":\"payments/cards/auth\",\"payload\":\"late\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("urn:meshline:problem:invalid-state"));
    }

    @Test
    void nackUntilDeadLetterOpensAnIncident() throws Exception {
        String meshId = createMesh("payments-prod");
        String brokerId = provision(meshId, "settle-gcp");
        agent.tick();
        agent.tick();
        agent.tick();
        mvc.perform(post("/api/v1/brokers/" + brokerId + "/queues")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"settlement.inbound\",\"maxDeliveries\":2,\"filter\":\"payments/settlement/>\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/brokers/" + brokerId + "/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"topic\":\"payments/settlement/post\",\"payload\":\"{\\\"instructionId\\\":\\\"set_2201\\\"}\"}"))
                .andExpect(status().isOk());

        String last = null;
        for (int i = 0; i < 2; i++) {
            MvcResult delivery = mvc.perform(post("/api/v1/brokers/" + brokerId + "/queues/settlement.inbound/receive"))
                    .andExpect(status().isOk())
                    .andReturn();
            String receipt = json(delivery).get("receipt").asText();
            MvcResult settled = mvc.perform(post("/api/v1/brokers/" + brokerId + "/queues/settlement.inbound/settle")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"receipt\":\"" + receipt + "\",\"outcome\":\"nack\"}"))
                    .andExpect(status().isOk())
                    .andReturn();
            last = json(settled).get("outcome").asText();
        }
        assertEquals("DEAD_LETTERED", last);
        mvc.perform(get("/api/v1/brokers/" + brokerId))
                .andExpect(jsonPath("$.actualState").value("DEGRADED"));
        mvc.perform(get("/api/v1/incidents"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].queueName").value("settlement.inbound"))
                .andExpect(jsonPath("$.items[0].open").value(true));
        mvc.perform(get("/api/v1/brokers/" + brokerId + "/queues/settlement.inbound/dead-letters"))
                .andExpect(jsonPath("$[0].deadReason").exists());
    }

    @Test
    void paginationDoesNotSkipOrRepeat() throws Exception {
        for (int i = 0; i < 5; i++) {
            createMesh("mesh-" + i);
        }
        Set<String> seen = new HashSet<>();
        String token = null;
        int pages = 0;
        do {
            String url = token == null ? "/api/v1/meshes?pageSize=2" : "/api/v1/meshes?pageSize=2&pageToken=" + token;
            MvcResult page = mvc.perform(get(url)).andExpect(status().isOk()).andReturn();
            JsonNode body = json(page);
            assertEquals(true, body.get("items").size() > 0);
            for (JsonNode item : body.get("items")) {
                String name = item.get("name").asText();
                assertEquals(true, seen.add(name), name);
            }
            token = body.get("nextPageToken").isNull() ? null : body.get("nextPageToken").asText();
            pages++;
        } while (token != null && pages < 10);
        assertEquals(5, seen.size());
        assertEquals(3, pages);
    }

    @Test
    void unknownVersionAndBadPageAndMissingKeyAreProblems() throws Exception {
        mvc.perform(get("/api/v2/meshes"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Content-Type", org.hamcrest.Matchers.containsString("application/problem+json")))
                .andExpect(jsonPath("$.type").value("urn:meshline:problem:unsupported-version"));
        mvc.perform(get("/api/v1/meshes?pageSize=0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:meshline:problem:validation"));
        mvc.perform(post("/api/v1/meshes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"payments-prod\",\"description\":\"Card mesh\",\"environment\":\"production\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/meshes/" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:meshline:problem:not-found"));
        mvc.perform(get("/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("up"));
    }

    @Test
    void disabledRegionIsRejectedBeforeAnOperationExists() throws Exception {
        String meshId = createMesh("payments-prod");
        mvc.perform(post("/api/v1/brokers")
                        .header("Idempotency-Key", "bad-region")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"meshId":"%s","name":"nope","provider":"aws","region":"mars-1","plan":"developer"}
                                """.formatted(meshId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value("urn:meshline:problem:validation"));
        assertEquals(0, brokers.count());
        assertEquals(0, operations.count());
    }

    private String provision(String meshId, String name) throws Exception {
        MvcResult created = mvc.perform(post("/api/v1/brokers")
                        .header("Idempotency-Key", "key-" + name)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"meshId":"%s","name":"%s","provider":"aws","region":"ca-central-1","plan":"developer"}
                                """.formatted(meshId, name)))
                .andExpect(status().isAccepted())
                .andReturn();
        String brokerId = json(created).get("brokerId").asText();
        assertNotEquals("", brokerId);
        return brokerId;
    }

    private String createMesh(String name) throws Exception {
        MvcResult created = mvc.perform(post("/api/v1/meshes")
                        .header("Idempotency-Key", "mesh-" + name)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"%s","description":"Card authorization mesh","environment":"production"}
                                """.formatted(name)))
                .andExpect(status().isCreated())
                .andReturn();
        return json(created).get("id").asText();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(result.getResponse().getContentAsString());
    }
}
