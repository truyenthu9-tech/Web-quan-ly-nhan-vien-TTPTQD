package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Map;

@RestController
class ZaloWebhook {
    private final Path secretFile,eventFile;
    private final String expectedName,marker;
    private final ObjectMapper json;
    ZaloWebhook(ObjectMapper json,@Value("${DRS_ZALO_WEBHOOK_SECRET_FILE:}") String secretFile,
            @Value("${DRS_ZALO_VERIFIED_EVENT_FILE:}") String eventFile,
            @Value("${DRS_ZALO_VERIFY_NAME:}") String expectedName,
            @Value("${DRS_ZALO_VERIFY_MARKER:}") String marker){
        this.json=json;this.secretFile=Path.of(secretFile);this.eventFile=Path.of(eventFile);
        this.expectedName=expectedName;this.marker=marker;
    }
    @PostMapping("/integrations/zalo/webhook")
    synchronized Map<String,Boolean> receive(@RequestHeader(value="X-Bot-Api-Secret-Token",required=false) String header,
            @RequestBody JsonNode body){
        String secret;
        try {secret=Files.readString(secretFile).strip();}
        catch(Exception e){throw Remote.error(503,"Webhook unavailable");}
        if(secret.length()<8 || header==null || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8),header.getBytes(StandardCharsets.UTF_8)))
            throw Remote.error(403,"Webhook authentication failed");
        JsonNode event=body.has("result")?body.path("result"):body;
        var message=event.path("message");var from=message.path("from");var chat=message.path("chat");
        if(!expectedName.isBlank() && !marker.isBlank() && expectedName.equals(from.path("display_name").asText())
                && !from.path("is_bot").asBoolean(true) && "PRIVATE".equals(chat.path("chat_type").asText())
                && !chat.path("id").asText().isBlank() && marker.equals(message.path("text").asText().strip())){
            try {
                var temporary=Files.createTempFile(eventFile.toAbsolutePath().getParent(),"zalo-event-",".tmp");
                try {
                    json.writeValue(temporary.toFile(),Map.of("chatId",chat.path("id").asText(),"name",expectedName,
                            "messageId",message.path("message_id").asText(),"verified",true));
                    Files.move(temporary,eventFile,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
                } finally {Files.deleteIfExists(temporary);}
            } catch(Exception e){throw Remote.error(503,"Webhook persistence unavailable");}
        }
        return Map.of("ok",true);
    }
}
