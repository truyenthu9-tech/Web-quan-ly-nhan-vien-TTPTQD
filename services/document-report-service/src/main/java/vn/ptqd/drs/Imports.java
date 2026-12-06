package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import static vn.ptqd.drs.Remote.error;

@Service
class Imports {
    private static final int MAX_IDENTITY_KEY_LENGTH=200;
    record Batch(UUID id, UUID projectId,UUID ownerId,UUID fileRef,String name,String status,long revision,String lastError){}
    record Row(UUID rowId,JsonNode sourceLocator,JsonNode rawData,JsonNode draftData,JsonNode validation,boolean confirmed){}
    static final RowMapper<Batch> BATCH=(r,i)->new Batch(r.getObject("id",UUID.class),r.getObject("project_id",UUID.class),r.getObject("owner_id",UUID.class),
            r.getObject("file_ref",UUID.class),r.getString("original_name"),r.getString("status"),r.getLong("revision"),r.getString("last_error"));
    final Jobs jobs; final JdbcTemplate db; final Remote remote; final DocumentExtractor office; final Path files;
    private final int maxFileBytes;
    Imports(Jobs jobs,JdbcTemplate db,Remote remote,DocumentExtractor office,@Value("${drs.files}") String files,
            @Value("${spring.servlet.multipart.max-file-size}") String fileLimit){
        this.jobs=jobs;this.db=db;this.remote=remote;this.office=office;this.files=Path.of(files).toAbsolutePath().normalize();
        long limit=DataSize.parse(fileLimit).toBytes();
        if(limit<1 || limit>=Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid import file size limit");
        this.maxFileBytes=(int)limit;
    }
    static void key(String k){if(k==null || k.isBlank() || k.length()>180)throw error(400,"Idempotency-Key không hợp lệ");}
    static int offset(int page,int size){if(page<0 || size<1 || size>200 || (long)page*size>Integer.MAX_VALUE)throw error(400,"Trang không hợp lệ");return page*size;}
    static Map<String,Object> view(Batch b) {
        Map<String,Object> v=new LinkedHashMap<>();v.put("batchId",b.id);v.put("status",b.status);v.put("revision",b.revision);v.put("error",b.lastError);return v;
    }
    Batch find(UUID id,boolean lock){
        return db.query("select * from import_batch where id=?"+(lock?" for update":""),BATCH,id).stream().findFirst().orElseThrow(()->error(404,"Không tìm thấy lô"));
    }
    Batch owned(String bearer,UUID id,boolean lock){
        var actor=remote.actor(bearer,"EMPLOYEE");
        var b=find(id,lock);
        if(!b.ownerId.equals(actor))throw error(404,"Không tìm thấy lô");
        remote.membership(b.projectId,actor,bearer);return b;
    }
    static String sha(byte[] bytes){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private ImportOptions parseHttpOptions(String optionsJson){
        if(optionsJson==null || optionsJson.isBlank()) return ImportOptions.httpDefaults();
        ImportOptions options=jobs.parse(optionsJson,ImportOptions.class);
        if(options==null)throw error(400,"Cấu hình trích xuất không hợp lệ");
        return options.withDefaultUseAi(false);
    }
    private String validateFileName(MultipartFile upload){
        String name=Objects.requireNonNullElse(upload.getOriginalFilename(),"").replace('\\','/');
        name=name.substring(name.lastIndexOf('/')+1);
        if(name.isBlank() || name.length()>200 || name.chars().anyMatch(Character::isISOControl))throw error(400,"Tên tệp không hợp lệ");
        return name;
    }
    private byte[] readUpload(MultipartFile upload)throws IOException{
        if(upload==null || upload.isEmpty() || upload.getSize()>maxFileBytes)
            throw error(413,"Kích thước tệp không hợp lệ");
        try(var input=upload.getInputStream()){
            byte[] contents=input.readNBytes(maxFileBytes+1);
            if(contents.length==0 || contents.length>maxFileBytes)
                throw error(413,"Kích thước tệp không hợp lệ");
            return contents;
        }
    }
    public ImportInspection inspect(String bearer,UUID p,MultipartFile upload,String optionsJson)throws IOException {
        var actor=remote.actor(bearer,"EMPLOYEE");
        remote.membership(p,actor,bearer);
        byte[] contents=readUpload(upload);
        String name=validateFileName(upload);
        ImportOptions opts=parseHttpOptions(optionsJson);
        String suffix=name.contains(".")?name.substring(name.lastIndexOf('.')):"";
        Path tmp=Files.createTempFile("ptqd-inspect-",suffix);
        try {
            Files.write(tmp,contents);
            return office.inspect(tmp,name,opts);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> upload(String bearer,UUID p,String k,MultipartFile upload)throws IOException {
        return this.upload(bearer,p,k,upload,null);
    }
    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> upload(String bearer,UUID p,String k,MultipartFile upload,String optionsJson)throws IOException {
        key(k); var actor=remote.actor(bearer,"EMPLOYEE");remote.membership(p,actor,bearer);
        byte[] contents=readUpload(upload);
        String name=validateFileName(upload);
        ImportOptions opts=parseHttpOptions(optionsJson);
        String hash=sha(contents);UUID id=UUID.randomUUID();
        int inserted=db.update("""
                insert into import_batch(id,project_id,owner_id,file_ref,file_hash,original_name,upload_key,status)
                values(?,?,?,?,?,?,?,'QUEUED') on conflict(project_id,owner_id,upload_key) do nothing
                """,id,p,actor,id,hash,name,k);
        if(inserted==0){
            var previous=db.queryForMap("select id,file_hash from import_batch where project_id=? and owner_id=? and upload_key=?",p,actor,k);
            if(!hash.equals(previous.get("file_hash")))throw error(409,"Khóa tải đã dùng cho nội dung khác");
            UUID existingId=(UUID)previous.get("id");
            var priorOptions=db.query("""
                select (payload->'options')::text from job where job_key=?
                """,(r,i)->r.getString(1),"extract/"+existingId);
            String stored=priorOptions.isEmpty()?null:priorOptions.getFirst();
            ImportOptions original=stored==null?ImportOptions.httpDefaults()
                : jobs.parse(stored,ImportOptions.class).withDefaultUseAi(false);
            if(!original.equals(opts))throw error(409,"Khóa tải đã dùng với cấu hình trích xuất khác");
            return view(find(existingId,false));
        }
        Files.createDirectories(files);
        var file=files.resolve(id.toString());
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCompletion(int status){
                if(status!=STATUS_ROLLED_BACK)return;
                try{Files.deleteIfExists(file);}
                catch(IOException e){org.slf4j.LoggerFactory.getLogger(Imports.class).warn("Could not clean rolled-back import file {}",id);}
            }
        });
        Files.write(file,contents,StandardOpenOption.CREATE_NEW);
        office.check(file,name);
        Map<String,Object> jobPayload=new LinkedHashMap<>();
        jobPayload.put("batchId",id);
        jobPayload.put("options",opts);
        jobs.add("extract/"+id,"EXTRACT",jobPayload);
        return view(find(id,false));
    }
    Map<String,Object> list(String bearer, UUID project, int page, int size) {
        int offset=offset(page,size);
        var owner=remote.actor(bearer,"EMPLOYEE");
        remote.membership(project,owner,bearer);
        var items=db.query("""
            select * from import_batch where owner_id=? and project_id=?
            order by created_at desc,id limit ? offset ?
            """,BATCH,owner,project,size,offset).stream().map(batch->{
                var item=view(batch);
                item.put("originalName",batch.name());
                return item;
            }).toList();
        long total=db.queryForObject("select count(*) from import_batch where owner_id=? and project_id=?",Long.class,owner,project);
        return Map.of("items",items,"total",total,"page",page,"size",size);
    }
    List<Row> rows(UUID id,int offset,int limit){
        return db.query("""
                select id,source_locator::text,raw_data::text,draft_data::text,validation::text,confirmed
                from import_row where batch_id=? order by row_no limit ? offset ?
                """,(r,i)->new Row(r.getObject(1,UUID.class),jobs.decode(r.getString(2)),jobs.decode(r.getString(3)),jobs.decode(r.getString(4)),jobs.decode(r.getString(5)),r.getBoolean(6)),id,limit,offset);
    }
    long rowCount(UUID id){return db.queryForObject("select count(*) from import_row where batch_id=?",Long.class,id);}
    void revision(Batch b,long version){if(!b.status.equals("REVIEW") || b.revision!=version)throw error(409,"Lô đã đổi phiên bản hoặc trạng thái");}

    private static boolean isValidNonNegativeDecimal(String val){
        if(val==null || val.isBlank()) return true;
        try { return new BigDecimal(val.strip()).signum()>=0; }
        catch(NumberFormatException e){ return false; }
    }

    private ObjectNode reconcileEditedDraft(ObjectNode copy,boolean sourceReviewed){
        if(sourceReviewed && "true".equals(copy.path("_aiParsed").asText(""))) copy.put("_aiReviewed","true");
        String warningsRaw=copy.path("_warnings").asText("");
        if(warningsRaw.isBlank()) return copy;

        String fullName=copy.path("fullName").asText("").strip();
        String parcelNo=copy.path("parcelNo").asText("").strip();
        String mapSheet=copy.path("mapSheet").asText("").strip();
        String areaM2=copy.path("areaM2").asText("").strip();
        String totalArea=copy.path("totalAreaM2").asText("").strip();
        String remArea=copy.path("remainingAreaM2").asText("").strip();
        boolean publicLand="true".equals(copy.path("_publicLand").asText(""));

        boolean coreComplete=(publicLand || !fullName.isEmpty()) && !parcelNo.isEmpty() && !mapSheet.isEmpty() && !areaM2.isEmpty();
        boolean numbersValid=isValidNonNegativeDecimal(areaM2) && isValidNonNegativeDecimal(totalArea) && isValidNonNegativeDecimal(remArea);

        List<String> kept=new ArrayList<>();
        for(String w:warningsRaw.split(",")){
            String code=w.strip();
            if(code.isEmpty()) continue;
            if("NOT_FOUND".equals(code) && coreComplete) continue;
            if(sourceReviewed && ("INVALID_FORMAT".equals(code) || "NEGATIVE_AREA".equals(code)) && numbersValid) continue;
            if(sourceReviewed && ("CHAR_MISMATCH".equals(code) || "UNREADABLE".equals(code))) continue;
            kept.add(code);
        }
        if(kept.isEmpty()){
            copy.remove("_warnings");
            copy.remove("_issueDetails");
        } else {
            copy.put("_warnings",String.join(",",kept));
        }
        return copy;
    }

    @Transactional
    public Map<String,Object> edit(String bearer,UUID b,UUID row,JsonNode value,long revision,boolean sourceReviewed){
        var batch=owned(bearer,b,true);revision(batch,revision);
        if(!(value instanceof ObjectNode incoming) || value.size()>64 || value.toString().length()>64000)
            throw error(422,"Dòng nháp không hợp lệ");
        ObjectNode current=db.query("""
            select draft_data::text from import_row where id=? and batch_id=? and not confirmed
            """,(r,i)->(ObjectNode)jobs.decode(r.getString(1)),row,b).stream().findFirst()
            .orElseThrow(()->error(404,"Không tìm thấy dòng"));
        ObjectNode next=current.deepCopy();
        incoming.fields().forEachRemaining(field->{
            if(!field.getKey().startsWith("_")) next.set(field.getKey(),field.getValue());
        });
        if(incoming.has("identityKey")){
            JsonNode supplied=incoming.get("identityKey");
            String code=supplied.isTextual()?supplied.textValue().strip():null;
            if(code==null || code.length()>MAX_IDENTITY_KEY_LENGTH || code.chars().anyMatch(Character::isISOControl))
                throw error(422,"Mã hồ sơ dài tối đa 200 ký tự và không chứa ký tự điều khiển.");
            next.put("identityKey",code);
        }
        if(!sourceReviewed && "true".equals(next.path("_aiParsed").asText(""))) next.remove("_aiReviewed");
        ObjectNode cleaned=reconcileEditedDraft(next,sourceReviewed);
        if(db.update("update import_row set draft_data=?::jsonb,validation='[]',edited_by=? where id=? and batch_id=? and not confirmed",jobs.encode(cleaned),batch.ownerId,row,b)==0)
            throw error(404,"Không tìm thấy dòng");
        db.update("update import_batch set revision=revision+1,last_error=null,updated_at=now() where id=?",b);
        return Map.of("rowId",row,"draftData",cleaned,"validation",List.of(),"revision",revision+1);
    }
    @Transactional
    public Map<String,Object> merge(String bearer,UUID b,long revision,List<UUID> rowIds){
        var batch=owned(bearer,b,true);revision(batch,revision);
        if(rowIds==null || rowIds.size()<2) throw error(422,"Cần ít nhất 2 dòng để hợp nhất");
        var uniqueIds=new LinkedHashSet<>(rowIds);
        if(uniqueIds.size()!=rowIds.size() || uniqueIds.contains(null))
            throw error(422,"Danh sách dòng hợp nhất không hợp lệ");
        var all=rows(b,0,5000);
        var byId=new LinkedHashMap<UUID,Row>();
        for(var r:all) byId.put(r.rowId(),r);
        var group=new ArrayList<Row>();
        for(UUID rowId:uniqueIds){
            Row r=byId.get(rowId);
            if(r==null || r.confirmed()) throw error(409,"Dòng không hợp lệ hoặc đã xác nhận");
            group.add(r);
        }
        if(!strictExtractionIssues(group).isEmpty())
            throw error(422,"Cần rà soát lỗi và gợi ý AI của từng dòng trước khi hợp nhất");
        Row primary=group.getFirst();
        for(Row other:group.subList(1,group.size())){
            for(String field:List.of("fullName","parcelNo","mapSheet","locality")){
                String main=normalizeOwnerKey(primary.draftData().path(field).asText(""));
                String candidate=normalizeOwnerKey(other.draftData().path(field).asText(""));
                if(!main.equals(candidate) || (!"locality".equals(field) && main.isEmpty()))
                    throw error(422,"Chỉ hợp nhất các dòng của cùng người và cùng thửa đất");
            }
        }
        var merged=new LinkedHashMap<String,String>();
        primary.draftData().fields().forEachRemaining(e->{
            if(e.getValue()!=null && !e.getValue().isNull()) merged.put(e.getKey(),e.getValue().asText());
        });
        for(int i=1;i<group.size();i++){
            Row other=group.get(i);
            other.draftData().fields().forEachRemaining(e->{
                if(e.getValue()==null || e.getValue().isNull()) return;
                String val=e.getValue().asText().strip();
                if(val.isBlank()) return;
                String k=e.getKey();
                if(k.startsWith("_")) return;
                String existing=merged.getOrDefault(k,"").strip();
                if("identityKey".equals(k)){
                    if(val.equals(generatedRowCode(other.rowId()))) return;
                    if(existing.equals(generatedRowCode(primary.rowId()))) existing="";
                }
                if(existing.isBlank()){
                    merged.put(k,val);
                } else if("characteristics".equals(k)){
                    if(!existing.contains(val)) merged.put(k,existing+" · "+val);
                } else if(!existing.equals(val)){
                    throw error(422,"Hai dòng có dữ liệu khác nhau tại trường "+k+"; hãy đối chiếu trước khi hợp nhất");
                }
            });
        }
        JsonNode mergedNode=jobs.decode(jobs.encode(merged));
        db.update("update import_row set draft_data=?::jsonb,validation='[]',edited_by=? where id=? and batch_id=? and not confirmed",
                jobs.encode(mergedNode),batch.ownerId(),primary.rowId(),b);
        for(int i=1;i<group.size();i++){
            db.update("delete from import_row where id=? and batch_id=? and not confirmed",group.get(i).rowId(),b);
        }
        db.update("update import_batch set revision=revision+1,last_error=null,updated_at=now() where id=?",b);
        return Map.of("mergedRowId",primary.rowId(),"removedCount",group.size()-1,"revision",revision+1);
    }
    Map<String,Object> payload(Batch b,Collection<Row> rows){
        return Map.of("actorId",b.ownerId,"batchId",b.id,"revision",b.revision,"rows",rows.stream().map(r->Map.of("rowId",r.rowId,"draftData",r.draftData,"sourceLocator",r.sourceLocator)).toList());
    }

    private static final Set<String> BLOCKING_WARNINGS = Set.of(
        "CHAR_MISMATCH", "UNREADABLE", "INVALID_FORMAT", "NOT_FOUND", "NEGATIVE_AREA"
    );

    private static List<Row> identityConflicts(List<Row> rows){
        var byCode=new LinkedHashMap<String,List<Row>>();
        for(var row:rows){
            String code=row.draftData().path("identityKey").asText("").strip();
            if(!code.isEmpty()) byCode.computeIfAbsent(code,k->new ArrayList<>()).add(row);
        }
        var conflicts=new ArrayList<Row>();
        for(var group:byCode.values()){
            if(conflictingValues(group,"fullName") || conflictingValues(group,"address")) conflicts.addAll(group);
        }
        return conflicts;
    }

    private static boolean conflictingValues(List<Row> group,String field){
        return group.stream().map(row->row.draftData().path(field).asText("").strip())
                .filter(value->!value.isEmpty()).distinct().limit(2).count()>1;
    }

    private List<Map<String,Object>> strictExtractionIssues(Collection<Row> targetRows){
        List<Map<String,Object>> out=new ArrayList<>();
        for(Row r:targetRows){
            JsonNode d=r.draftData();
            String warnings=d.path("_warnings").asText("");
            String name=d.path("fullName").asText("").strip();
            String displayName=name.isEmpty()?"Dòng chưa có họ tên":name;
            if("true".equals(d.path("_aiParsed").asText("")) && !"true".equals(d.path("_aiReviewed").asText("")))
                out.add(Map.of("rowId",r.rowId(),"code","AI_REVIEW_REQUIRED","name",displayName));
            for(String code:warnings.split(",")){
                String trimmed=code.strip();
                if(!BLOCKING_WARNINGS.contains(trimmed)) continue;
                out.add(Map.of("rowId",r.rowId(),"code",trimmed,"name",displayName));
            }
        }
        return out;
    }

    @Transactional
    public JsonNode validate(String bearer,UUID id,long revision){
        var b=owned(bearer,id,true);revision(b,revision);
        List<Row> unconfirmed=rows(id,0,5000).stream().filter(r->!r.confirmed()).toList();
        JsonNode result=remote.imports(b.projectId,"validate",payload(b,unconfirmed),null,bearer);
        var localIssues=strictExtractionIssues(unconfirmed);
        if(result instanceof ObjectNode obj){
            ArrayNode arr=obj.path("issues").isArray()?(ArrayNode)obj.get("issues"):obj.putArray("issues");
            var reportedConflicts=new HashSet<String>();
            for(var issue:arr){
                if("IDENTITY_CONFLICT".equals(issue.path("code").asText()))
                    reportedConflicts.add(issue.path("rowId").asText());
            }
            for(var row:identityConflicts(unconfirmed)){
                if(!reportedConflicts.contains(row.rowId().toString()))
                    localIssues.add(Map.of("rowId",row.rowId(),"code","IDENTITY_CONFLICT",
                            "name",row.draftData().path("fullName").asText("")));
            }
            var blocked= new HashSet<String>();
            for(var issue:localIssues){
                arr.add(jobs.decode(jobs.encode(issue)));
                blocked.add(issue.get("rowId").toString());
            }
            if(obj.get("validRows") instanceof ArrayNode validRows){
                for(int i=validRows.size()-1;i>=0;i--){
                    if(blocked.contains(validRows.get(i).asText())) validRows.remove(i);
                }
            }
        }
        return result;
    }
    @Transactional
    public Map<String,Object> confirm(String bearer,UUID id,long revision,List<UUID> selected,String key){
        key(key);var b=owned(bearer,id,true);
        if(selected==null || selected.isEmpty() || selected.size()>5000 || selected.contains(null))throw error(422,"Chọn các dòng hợp lệ");
        var ids=new TreeSet<UUID>(selected);
        String jkey="confirm/"+id+"/"+key;
        var body=Map.of("batchId",id,"revision",revision,"ids",ids);
        var prior=db.query("select payload::text from job where job_key=?",(r,i)->jobs.decode(r.getString(1)),jkey);
        if(!prior.isEmpty()){
            if(!prior.getFirst().equals(jobs.decode(jobs.encode(body))))throw error(409,"Khóa xác nhận đã dùng");
            return view(b);
        }
        revision(b,revision);
        var unconfirmed=rows(id,0,5000).stream().filter(r->!r.confirmed()).toList();
        var rows=unconfirmed.stream().filter(r->ids.contains(r.rowId())).toList();
        if(ids.size()!=selected.size() || !rows.stream().map(Row::rowId).collect(java.util.stream.Collectors.toSet()).containsAll(ids))
            throw error(422,"Dòng không thuộc lô hoặc bị trùng");
        if(!strictExtractionIssues(rows).isEmpty())
            throw error(422,"Cần rà soát gợi ý AI và xử lý lỗi trích xuất trước khi xác nhận");
        if(identityConflicts(unconfirmed).stream().anyMatch(row->ids.contains(row.rowId())))
            throw error(422,"Thông tin hồ sơ không khớp với mã người dân. Hãy đối chiếu các dòng có cùng mã.");
        
        JsonNode result=remote.imports(b.projectId,"validate",payload(b,rows),null,bearer);
        if(!result.path("issues").isArray() || !result.path("issues").isEmpty())throw error(422,"Cần giải quyết lỗi trước xác nhận");
        db.update("update import_batch set status='CONFIRMING',last_error=null,updated_at=now() where id=?",id);
        jobs.add(jkey,"COMMIT",body);return view(find(id,false));
    }
    Runnable extract(JsonNode payload)throws IOException{
        UUID id=UUID.fromString(payload.path("batchId").asText());
        ImportOptions opts=payload.hasNonNull("options")
            ? jobs.convert(payload.get("options"),ImportOptions.class).withDefaultUseAi(false)
            : ImportOptions.httpDefaults();
        return extract(id,opts);
    }
    Runnable extract(UUID id)throws IOException{
        return extract(id,ImportOptions.httpDefaults());
    }
    private static String generatedRowCode(UUID rowId){
        return "HS-"+rowId.toString().substring(0,8).toUpperCase(Locale.ROOT);
    }
    private static String normalizeOwnerKey(String value){
        if(value==null) return "";
        return Normalizer.normalize(value,Normalizer.Form.NFC).replaceAll("\\s+"," ").strip().toLowerCase(Locale.ROOT);
    }
    private Runnable extract(UUID id,ImportOptions opts)throws IOException{
        var b=find(id,false);var drafts=office.read(files.resolve(b.fileRef.toString()),b.name,opts);
        Map<String,Set<String>> addressesByName=new HashMap<>();
        if(opts.groupOwnersEnabled()){
            for(var d:drafts){
                var v=d.values();
                String code=v.get("identityKey");
                if(code!=null && !code.isBlank()) continue;
                if("true".equals(v.get("_publicLand"))) continue;
                String name=normalizeOwnerKey(v.get("fullName"));
                String addr=normalizeOwnerKey(v.get("address"));
                if(!name.isEmpty() && !addr.isEmpty()){
                    addressesByName.computeIfAbsent(name,ignored->new HashSet<>()).add(addr);
                }
            }
        }
        return ()->{
            int n=0;
            for(var d:drafts){
                UUID rowId=UUID.randomUUID();
                var values=new LinkedHashMap<>(d.values());
                String code=values.get("identityKey");
                if(code==null || code.isBlank()){
                    String name=normalizeOwnerKey(values.get("fullName"));
                    String addr=normalizeOwnerKey(values.get("address"));
                    if(opts.groupOwnersEnabled() && !name.isEmpty() && !"true".equals(values.get("_publicLand"))){
                        Set<String> knownAddrs=addressesByName.getOrDefault(name,Set.of());
                        if(knownAddrs.size()<=1){
                            String sig=id+"|"+name;
                            values.put("identityKey","HS-"+sha(sig.getBytes(StandardCharsets.UTF_8)).substring(0,8).toUpperCase(Locale.ROOT));
                        } else if(!addr.isEmpty()){
                            String sig=id+"|"+name+"|"+addr;
                            values.put("identityKey","HS-"+sha(sig.getBytes(StandardCharsets.UTF_8)).substring(0,8).toUpperCase(Locale.ROOT));
                        } else {
                            values.put("identityKey",generatedRowCode(rowId));
                        }
                    } else {
                        values.put("identityKey",generatedRowCode(rowId));
                    }
                }
                db.update("""
                    insert into import_row(id,batch_id,row_no,source_locator,raw_data,draft_data)
                    values(?,?,?,?::jsonb,?::jsonb,?::jsonb)
                    """,rowId,id,++n,jobs.encode(d.source()),jobs.encode(d.raw()),jobs.encode(values));
            }
            db.update("update import_batch set status='REVIEW',revision=1,updated_at=now() where id=? and status in ('QUEUED','PROCESSING')",id);
        };
    }
    Runnable commit(JsonNode payload){
        var id=UUID.fromString(payload.path("batchId").asText());var b=find(id,false);
        if(!b.status.equals("CONFIRMING") || payload.path("revision").asLong()!=b.revision)throw error(409,"Phiên bản xác nhận đã thay đổi");
        var ids=new HashSet<UUID>(); payload.path("ids").forEach(i->ids.add(UUID.fromString(i.asText())));
        var selected=rows(id,0,5000).stream().filter(r->!r.confirmed && ids.contains(r.rowId)).toList();
        if(selected.size()!=ids.size())throw error(409,"Dòng đã thay đổi");
        var data=this.payload(b,selected);
        var receipt=remote.imports(b.projectId,"commit",data,id+"/"+b.revision,null);
        if(!receipt.hasNonNull("receiptId"))throw new IllegalStateException("Missing receipt");
        return ()->{
            for(UUID row:ids)db.update("update import_row set confirmed=true where id=? and batch_id=?",row,id);
            db.update("update import_batch set status=case when exists(select 1 from import_row where batch_id=? and not confirmed) then 'REVIEW' else 'CONFIRMED' end,revision=revision+1,updated_at=now() where id=?",id,id);
        };
    }
}
