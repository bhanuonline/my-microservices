package com.example.kafkalab.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The app against the default (PLAINTEXT, no authorizer) broker: security is off, and ACL calls explain why
 * they cannot work instead of failing obscurely. (Same annotations as StreamsIntegrationTest → shared context.)
 */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@AutoConfigureMockMvc
@EmbeddedKafka(partitions = 1, kraft = true)
class SecurityEndpointsTest {

    @Autowired MockMvc mvc;

    @Test
    void configShowsSecurityOffAndNoSecrets() throws Exception {
        String body = mvc.perform(get("/kafka/security/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.protocol").value("PLAINTEXT"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContainIgnoringCase("password");
    }

    @Test
    void aclCallsOnABrokerWithoutAuthorizerReturn409WithAnExplanation() throws Exception {
        mvc.perform(get("/kafka/security/acls"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("no authorizer")));
        mvc.perform(post("/kafka/security/acls/producer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"principal\":\"User:alice\",\"topic\":\"lab.x\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void probeAgainstAPlaintextBrokerFailsAuthentication() throws Exception {
        // SASL handshake against a PLAINTEXT listener → the client cannot authenticate
        mvc.perform(post("/kafka/security/probe").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"x\",\"mechanism\":\"PLAIN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authentication").value(org.hamcrest.Matchers.not("OK")));
    }
}
