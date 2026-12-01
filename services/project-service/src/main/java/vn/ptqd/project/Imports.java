package vn.ptqd.project;

import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/internal/v1/projects/{p}")
@Transactional
class Imports {
    private final ProjectStore s;
    private final IdentityClient identity;
    private final String policy;
    Imports(ProjectStore s, IdentityClient identity,@Value("${ptqd.import-policy}") String policy) {this.s=s;this.identity=identity;this.policy=policy;}
    record Row(@NotNull UUID rowId,@NotNull JsonNode sourceLocator,@NotNull JsonNode draftData) {}
    record Batch(@NotNull UUID actorId,@NotNull UUID batchId,@Min(0) long revision,@NotEmpty List<@Valid @NotNull Row> rows) {}
    @GetMapping("/membership")
    Map<String,Object> membership(@PathVariable UUID p,@RequestParam UUID employeeId,@RequestHeader("Authorization") String token,@RequestAttribute String requestId) {
        Actor a=identity.user(token,requestId);a.requireRole("EMPLOYEE");
        ApiFailure.require(a.id().equals(employeeId),403,"FORBIDDEN");
        return Map.of("membershipId",s.member(p,employeeId,false),"active",true);
    }
    private static String field(Row r,String name) {
        JsonNode v=r.draftData.get(name);
        return v==null || v.isNull()?null:v.asText().strip();
    }
    private static boolean missing(String value) {return value==null || value.isBlank();}
    private String parcelKey(Row r) {
        if(missing(field(r,"mapSheet")) || missing(field(r,"parcelNo"))) return null;
        return s.encode(List.of(Objects.toString(field(r,"locality"),""),field(r,"mapSheet"),field(r,"parcelNo")));
    }
    private static boolean conflicts(String stored, String incoming) {
        return !missing(stored) && !missing(incoming) && !stored.equals(incoming);
    }
    private String issue(Row r,UUID p,UUID m,UUID batchId) {
        if(missing(field(r,"fullName"))) return "MISSING_fullName";
        if(r.sourceLocator.isNull() || r.sourceLocator.isEmpty()) return "MISSING_SOURCE";
        String area=field(r,"areaM2");
        if(!missing(area)) try {
            if(new BigDecimal(area).signum()<0) return "INVALID_AREA";
        } catch(NumberFormatException e) {return "INVALID_AREA";}
        if(s.db.queryForObject("SELECT exists(SELECT 1 FROM imported_source_row WHERE batch_id=? AND row_id=?)",Boolean.class,batchId,r.rowId)) return "ROW_ALREADY_CONFIRMED";
        if(missing(field(r,"identityKey"))) return null;
        var citizens=s.db.queryForList("SELECT id,full_name,address FROM citizen WHERE identity_key=?",field(r,"identityKey"));
        if(citizens.isEmpty()) return null;
        var c=citizens.getFirst(); String address=field(r,"address");
        if(!c.get("full_name").equals(field(r,"fullName")) || conflicts((String)c.get("address"),address)) return "IDENTITY_CONFLICT";
        var pcs=s.db.queryForList("SELECT id FROM project_citizen WHERE project_id=? AND citizen_id=?",p,c.get("id"));
        if(pcs.isEmpty()) return null;
        var pc=pcs.getFirst().get("id");
        if(s.db.queryForObject("SELECT exists(SELECT 1 FROM assignment WHERE project_citizen_id=? AND ended_at IS NULL AND membership_id<>?)",Boolean.class,pc,m)) return "ALREADY_ASSIGNED";
        if(parcelKey(r)!=null && s.db.queryForObject("SELECT exists(SELECT 1 FROM parcel WHERE project_citizen_id=? AND parcel_key=?)",Boolean.class,pc,parcelKey(r))) return "DUPLICATE_PARCEL";
        return null;
    }
    @PostMapping("/imports/validate")
    Map<String,Object> validate(@PathVariable UUID p,@RequestBody @Valid Batch b,@RequestAttribute String requestId) {
        identity.employee(b.actorId,requestId);UUID m=s.member(p,b.actorId,false);
        var valid=new ArrayList<UUID>(); var issues=new ArrayList<Map<String,Object>>(); var seen=new HashSet<String>();
        var names=new HashMap<String,String>(); var addresses=new HashMap<String,String>(); var ids=new HashSet<UUID>();
        for(Row row:b.rows) {
            String reason=issue(row,p,m,b.batchId);
            if(reason==null) {
                String key=field(row,"identityKey"), name=field(row,"fullName");
                String old=missing(key)?null:names.putIfAbsent(key,name);
                String address=field(row,"address");
                if(!missing(key) && (conflicts(old,name) || conflicts(addresses.get(key),address))) reason="IDENTITY_CONFLICT";
                else if(!ids.add(row.rowId) || (parcelKey(row)!=null && !missing(key) && !seen.add(s.encode(List.of(key,parcelKey(row)))))) reason="DUPLICATE_ROW";
                else if(!missing(key) && !missing(address)) addresses.put(key,address);
            }
            if(reason==null) valid.add(row.rowId);
            else issues.add(Map.of("rowId",row.rowId,"code",reason,
                "name",Objects.toString(field(row,"fullName"),"Dòng chưa có họ tên")));
        }
        return Map.of("validRows",valid,"issues",issues);
    }
    @PostMapping("/imports/commit")
    JsonNode commit(@PathVariable UUID p,@Valid @RequestBody Batch b,@RequestHeader("Idempotency-Key") String key,@RequestAttribute String requestId) throws Exception {
        ApiFailure.require("CENTER_RECORD".equals(policy),422,"PENDING_Q05");
        ApiFailure.require(!key.isBlank() && key.length()<=200,400,"INVALID_KEY");
        s.lockKey("commit:"+key);
        String hash=s.hash(List.of(p,b));
        var receipts=s.db.queryForList("SELECT payload_hash,response_data::text response FROM import_receipt WHERE idempotency_key=?",key);
        if(!receipts.isEmpty()) {
            ApiFailure.require(hash.equals(receipts.getFirst().get("payload_hash")),409,"KEY_CONFLICT");
            return s.json.readTree((String)receipts.getFirst().get("response"));
        }
        identity.employee(b.actorId,requestId);
        s.writable(b.actorId);
        s.one("SELECT id FROM project WHERE id=? FOR UPDATE",p);
        UUID m=s.member(p,b.actorId,true);
        int citizens=0,assignments=0,parcels=0;
        // Different projects can refer to the same citizens. Lock them in a common order.
        var orderedRows = b.rows.stream().sorted(Comparator.comparing(
            (Row row) -> field(row,"identityKey"), Comparator.nullsFirst(Comparator.naturalOrder())
        ).thenComparing(Row::rowId)).toList();
        for(Row row:orderedRows) {
            String err=issue(row,p,m,b.batchId);
            if(err!=null) throw new ApiFailure(err.startsWith("MISSING") || err.startsWith("INVALID")?422:409,err);
            String person=field(row,"identityKey");
            String name = field(row,"fullName");
            String address = field(row,"address");
            Map<String,Object> c;
            if(missing(person)) {
                c = s.one("INSERT INTO citizen(identity_key,full_name,address) VALUES(NULL,?,nullif(?,'')) RETURNING id,full_name,address",name,address);
                citizens++;
            } else {
                citizens += s.db.update("""
                    INSERT INTO citizen(identity_key,full_name,address) VALUES(?,?,nullif(?,''))
                    ON CONFLICT(identity_key) DO NOTHING
                    """,person,name,address);
                c = s.one("SELECT id,full_name,address FROM citizen WHERE identity_key=? FOR UPDATE",person);
            }
            String storedAddress = (String)c.get("address");
            ApiFailure.require(name.equals(c.get("full_name")) && !conflicts(storedAddress,address),409,"IDENTITY_CONFLICT");
            if (missing(storedAddress) && !missing(address)) {
                s.db.update("UPDATE citizen SET address=?,version=version+1 WHERE id=?",address,c.get("id"));
            }
            String ref=s.encode(Map.of("batchId",b.batchId,"rowId",row.rowId,"locator",row.sourceLocator,"assignedEmployee",Objects.toString(field(row,"assignedEmployee"),"")));
            s.db.update("INSERT INTO project_citizen(project_id,citizen_id,source_ref) VALUES(?,?,?) ON CONFLICT DO NOTHING",p,c.get("id"),ref);
            UUID pc=(UUID)s.one("SELECT id FROM project_citizen WHERE project_id=? AND citizen_id=?",p,c.get("id")).get("id");
            assignments+=s.db.update("INSERT INTO assignment(project_id,project_citizen_id,membership_id,source_ref) VALUES(?,?,?,?) ON CONFLICT(project_citizen_id) WHERE ended_at IS NULL DO NOTHING",p,pc,m,ref);
            if(parcelKey(row)!=null || !missing(field(row,"areaM2"))) {
                String chars=field(row,"characteristics");
                String proc=field(row,"processingStatus");
                String mergedChars=missing(proc)?chars:(missing(chars)?"Trạng thái: "+proc:chars+" · Trạng thái: "+proc);
                parcels+=s.db.update("""
                    INSERT INTO parcel(project_citizen_id,parcel_key,locality,parcel_no,map_sheet,area_m2,land_use,crops,characteristics,source_ref)
                    VALUES(?,?,nullif(?,''),?,?,cast(nullif(?,'') AS numeric),?,?,?,?)
                    """,pc,parcelKey(row),field(row,"locality"),field(row,"parcelNo"),field(row,"mapSheet"),field(row,"areaM2"),field(row,"landUse"),field(row,"crops"),mergedChars,ref);
            }
            s.db.update("INSERT INTO imported_source_row VALUES(?,?)",b.batchId,row.rowId);
        }
        var response=Map.of("receiptId",key,"createdCitizens",citizens,"createdParcels",parcels,"assignedCount",assignments);
        String data=s.encode(response);
        s.db.update("INSERT INTO import_receipt(idempotency_key,project_id,actor_id,batch_id,revision,payload_hash,response_data) VALUES(?,?,?,?,?,?,cast(? AS jsonb))",key,p,b.actorId,b.batchId,b.revision,hash,data);
        s.audit(p,b.actorId,"IMPORT_CONFIRMED","import_batch",b.batchId);
        return s.json.readTree(data);
    }
}
