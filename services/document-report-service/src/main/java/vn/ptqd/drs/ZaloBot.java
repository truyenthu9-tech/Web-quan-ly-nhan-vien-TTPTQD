package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

@Component
class ZaloBot {
    record Result(String status,String messageId,String error) {}
    private final ObjectMapper json;
    private final Path tokenFile;
    private final URI origin;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    @org.springframework.beans.factory.annotation.Autowired
    ZaloBot(ObjectMapper json,@Value("${DRS_ZALO_TOKEN_FILE:}") String tokenFile){
        this(json,Path.of(tokenFile),URI.create("https://bot-api.zaloplatforms.com"));
    }
    ZaloBot(ObjectMapper json,Path tokenFile,URI origin){this.json=json;this.tokenFile=tokenFile;this.origin=origin;}

    Result send(String chatId,String text){
        String token;
        try {
            token=Files.readString(tokenFile).strip();
            if(!token.matches("[0-9]+:[A-Za-z0-9_-]+")) return new Result("FAILED",null,"TOKEN_INVALID");
        } catch(Exception e){return new Result("RETRY",null,"TOKEN_UNAVAILABLE");}
        try {
            var request=HttpRequest.newBuilder(origin.resolve("/bot"+token+"/sendMessage"))
                    .timeout(Duration.ofSeconds(8)).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of("chat_id",chatId,"text",text)))).build();
            var response=client.send(request,HttpResponse.BodyHandlers.ofString());
            int status=response.statusCode();
            if(status==429) return new Result("RETRY",null,"RATE_LIMIT");
            if(status>=500) return new Result("UNKNOWN",null,"UPSTREAM_5XX");
            if(status<200 || status>=300) return new Result("FAILED",null,"HTTP_"+status);
            var body=json.readTree(response.body());
            String messageId=body.path("result").path("message_id").asText();
            if(body.path("ok").asBoolean() && !messageId.isBlank()) return new Result("SENT",messageId,null);
            return new Result("UNKNOWN",null,"UNCONFIRMED_RESPONSE");
        } catch(ConnectException | HttpConnectTimeoutException e){return new Result("RETRY",null,"CONNECT_FAILED");}
        catch(InterruptedException e){Thread.currentThread().interrupt();return new Result("UNKNOWN",null,"INTERRUPTED");}
        catch(Exception e){return new Result("UNKNOWN",null,"NO_CONFIRMED_RESPONSE");}
    }

    static String text(JsonNode p){
        long total=p.path("total").asLong(),green=p.path("green").asLong();
        if(total<=0 || green<0 || green>total || p.path("employeeName").asText().isBlank()
                || p.path("projectName").asText().isBlank() || p.path("stepNo").asInt()<1 || p.path("stepNo").asInt()>12)
            throw new IllegalArgumentException("Incomplete alert");
        String deadline=OffsetDateTime.parse(p.path("deadline").asText()).atZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh"))
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        var percent=BigDecimal.valueOf(green).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total),1,RoundingMode.HALF_UP).stripTrailingZeros();
        String text="🔴 CẢNH BÁO QUÁ HẠN\n\nHệ thống quản lý dự án TTPTQĐ\n\nNhân viên: "+p.path("employeeName").asText()
                +"\nDự án: "+p.path("projectName").asText()+"\nCông việc: Bước "+String.format("%02d",p.path("stepNo").asInt())
                +"\nThời hạn: "+deadline+" (Asia/Ho_Chi_Minh)\nTiến độ: "+percent.toPlainString()+"%"
                +"\nĐã hoàn thành: "+green+"/"+total+" hồ sơ\nChưa hoàn thành: "+(total-green)+" hồ sơ";
        if(text.length()>2000) throw new IllegalArgumentException("Alert too long");
        return text;
    }
}
