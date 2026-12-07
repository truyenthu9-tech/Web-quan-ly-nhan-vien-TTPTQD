package vn.ptqd.drs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.net.*;
import static org.assertj.core.api.Assertions.assertThat;

class ZaloBotTest {
    @TempDir Path directory;
    @Test void distinguishesConfirmedRejectedAndUnknownResponses() throws Exception {
        var token=directory.resolve("token");
        Files.writeString(token,"123:synthetic_test_token");
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        int[] code={200};
        String[] body={"{\"ok\":true,\"result\":{\"message_id\":\"sample\"}}"};
        server.createContext("/",exchange->{
            var request=new ObjectMapper().readTree(exchange.getRequestBody());
            assertThat(request.path("chat_id").asText()).isEqualTo("fake-chat");
            byte[] response=body[0].getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code[0],response.length);
            exchange.getResponseBody().write(response);exchange.close();
        });
        server.start();
        var bot=new ZaloBot(new ObjectMapper(),token,URI.create("http://127.0.0.1:"+server.getAddress().getPort()));
        try {
            assertThat(bot.send("fake-chat","thử nghiệm").status()).isEqualTo("SENT");
            code[0]=429;assertThat(bot.send("fake-chat","test").status()).isEqualTo("RETRY");
            code[0]=401;assertThat(bot.send("fake-chat","test").status()).isEqualTo("FAILED");
            code[0]=500;assertThat(bot.send("fake-chat","test").status()).isEqualTo("UNKNOWN");
            code[0]=200;body[0]="{}";assertThat(bot.send("fake-chat","test").status()).isEqualTo("UNKNOWN");
        } finally {server.stop(0);}
        assertThat(bot.send("fake-chat","test").status()).isEqualTo("RETRY");
    }
    @Test void formatsOnlyApprovedAggregateFields() throws Exception {
        var payload=new ObjectMapper().readTree("""
            {"employeeName":"Nhân viên giả A","projectName":"Dự án giả","stepNo":4,
             "total":20,"green":12,"deadline":"2026-12-08T00:00:00Z","citizenName":"must-not-leak"}
            """);
        assertThat(ZaloBot.text(payload)).contains("60%","12/20","8 hồ sơ","Bước 04","08/12/2026 07:00")
                .doesNotContain("must-not-leak");
    }
}
