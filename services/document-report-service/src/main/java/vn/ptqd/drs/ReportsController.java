package vn.ptqd.drs;

import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1")
class ReportsController {
    final Reports reports;
    ReportsController(Reports reports){this.reports=reports;}
    UUID user(String token){return reports.director(token);}
    @GetMapping("/notifications")
    Object notices(@RequestHeader(value="Authorization",required=false) String bearer,@RequestParam(defaultValue="false") boolean unread,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){
        var actor=reports.anyUser(bearer);
        if("EMPLOYEE".equals(actor.role())) reports.syncScheduleDecisions(actor.id());
        return reports.page(actor.id(),true,unread,page,size,null,null);
    }
    record Mark(boolean read){}
    @PatchMapping("/notifications/{id}/read")
    Object read(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id,@RequestBody Mark body){
        var actor=reports.anyUser(bearer);
        if(!body.read)throw Remote.error(400,"Giá trị read phải là true"); return reports.read(actor.id(),id);
    }
    @GetMapping("/reports/weekly")
    Object reports(@RequestHeader(value="Authorization",required=false) String bearer,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="50") int size,@RequestParam(required=false) LocalDate from,@RequestParam(required=false) LocalDate to){
        UUID user=user(bearer);if(from!=null && to!=null && from.isAfter(to))throw Remote.error(422,"Khoảng thời gian không hợp lệ");
        return reports.page(user,false,false,page,size,from,to);
    }
    @GetMapping("/reports/weekly/{id}")
    Object detail(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id){return reports.detail(user(bearer),id);}
}
