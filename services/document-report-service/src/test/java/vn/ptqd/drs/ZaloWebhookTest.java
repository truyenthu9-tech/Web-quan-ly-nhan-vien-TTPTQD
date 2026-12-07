package vn.ptqd.drs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.*;

class ZaloWebhookTest {
    @TempDir Path directory;
    @Test void acceptsOnlyAuthenticatedMatchingPrivateConfirmation() throws Exception {
        var json=new ObjectMapper();var secret=directory.resolve("secret");var event=directory.resolve("event.json");
        Files.writeString(secret,"synthetic-webhook-secret");
        var webhook=new ZaloWebhook(json,secret.toString(),event.toString(),"Test user","TEST VERIFY");
        var body=json.readTree("""
            {"message":{"from":{"display_name":"Test user","is_bot":false},
             "chat":{"id":"synthetic-chat","chat_type":"PRIVATE"},"text":"TEST VERIFY","message_id":"synthetic-message"}}
            """);
        assertThatThrownBy(()->webhook.receive("wrong",body)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThat(Files.exists(event)).isFalse();
        webhook.receive("synthetic-webhook-secret",body);
        assertThat(json.readTree(Files.readString(event)).path("chatId").asText()).isEqualTo("synthetic-chat");
        Files.delete(event);
        webhook.receive("synthetic-webhook-secret",json.readTree("{}"));
        assertThat(Files.exists(event)).isFalse();
        ((com.fasterxml.jackson.databind.node.ObjectNode)body.path("message").path("chat")).put("chat_type","GROUP");
        webhook.receive("synthetic-webhook-secret",body);
        assertThat(Files.exists(event)).isFalse();
    }
}
