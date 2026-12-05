package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.HttpStatus;
import java.util.*;
import java.io.IOException;

@RestController
@RequestMapping("/api/v1")
class ImportController {
    final Imports imports;
    ImportController(Imports imports){this.imports=imports;}
    record Edit(JsonNode draftData,long revision,boolean sourceReviewed){}
    record Revision(long revision){}
    record Confirm(long revision,List<UUID> confirmedRowIds){}
    record Merge(long revision,List<UUID> rowIds){}
    @GetMapping("/projects/{p}/imports")
    Object list(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID p,
                @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){
        return imports.list(bearer,p,page,size);
    }
    @PostMapping("/projects/{p}/imports/inspect")
    Object inspect(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID p,
                   @RequestParam MultipartFile file,@RequestParam(value="options",required=false) String options)throws IOException{
        return imports.inspect(bearer,p,file,options);
    }
    @PostMapping("/projects/{p}/imports") @ResponseStatus(HttpStatus.ACCEPTED)
    Object upload(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID p,
                  @RequestHeader("Idempotency-Key") String key,@RequestParam MultipartFile file,
                  @RequestParam(value="options",required=false) String options)throws IOException{
        return imports.upload(bearer,p,key,file,options);
    }
    @GetMapping("/imports/{id}")
    Object get(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id){return Imports.view(imports.owned(bearer,id,false));}
    @GetMapping("/imports/{id}/rows")
    Object rows(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="50") int size){
        var b=imports.owned(bearer,id,false);
        if(b.status().equals("QUEUED")||b.status().equals("PROCESSING"))throw Remote.error(409,"Bản nháp đang xử lý");
        return Map.of("items",imports.rows(id,Imports.offset(page,size),size),"page",page,"size",size,"total",
                imports.rowCount(id));
    }
    @PatchMapping("/imports/{id}/rows/{row}")
    Object edit(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id,@PathVariable UUID row,@RequestBody Edit e){
        return imports.edit(bearer,id,row,e.draftData,e.revision,e.sourceReviewed);
    }
    @PostMapping("/imports/{id}/validate")
    Object validate(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id,@RequestBody Revision r){return imports.validate(bearer,id,r.revision);}
    @PostMapping("/imports/{id}/confirm") @ResponseStatus(HttpStatus.ACCEPTED)
    Object confirm(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id,@RequestHeader("Idempotency-Key") String k,@RequestBody Confirm c){return imports.confirm(bearer,id,c.revision,c.confirmedRowIds,k);}
    @PostMapping("/imports/{id}/merge")
    Object merge(@RequestHeader(value="Authorization",required=false) String bearer,@PathVariable UUID id,@RequestBody Merge m){return imports.merge(bearer,id,m.revision,m.rowIds);}
}
