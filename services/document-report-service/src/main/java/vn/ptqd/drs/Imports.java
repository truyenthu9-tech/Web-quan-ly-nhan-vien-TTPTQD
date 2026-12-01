package vn.ptqd.drs;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import static vn.ptqd.drs.Remote.error;

@Service
class Imports {
    record Batch(UUID id, UUID projectId,UUID ownerId,UUID fileRef,String name,String status,long revision,String lastError){}
    record Row(UUID rowId,JsonNode sourceLocator,JsonNode rawData,JsonNode draftData,JsonNode validation,boolean confirmed){}
    static final RowMapper<Batch> BATCH=(r,i)->new Batch(r.getObject("id",UUID.class),r.getObject("project_id",UUID.class),r.getObject("owner_id",UUID.class),
            r.getObject("file_ref",UUID.class),r.getString("original_name"),r.getString("status"),r.getLong("revision"),r.getString("last_error"));
    final Jobs jobs; final JdbcTemplate db; final Remote remote; final DocumentExtractor office; final Path files;
    Imports(Jobs jobs,JdbcTemplate db,Remote remote,DocumentExtractor office,@Value("${drs.files}") String files){
        this.jobs=jobs;this.db=db;this.remote=remote;this.office=office;this.files=Path.of(files).toAbsolutePath().normalize();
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
    @Transactional(rollbackFor=Exception.class)
    public Map<String,Object> upload(String bearer,UUID p,String k,MultipartFile upload)throws IOException {
        key(k); var actor=remote.actor(bearer,"EMPLOYEE");remote.membership(p,actor,bearer);
        if(upload.isEmpty() || upload.getSize()>8L*1024*1024)throw error(413,"Kích thước tệp không hợp lệ");
        String name=Objects.requireNonNullElse(upload.getOriginalFilename(),"").replace('\\','/');
        name=name.substring(name.lastIndexOf('/')+1);
        if(name.isBlank() || name.length()>200 || name.chars().anyMatch(Character::isISOControl))throw error(400,"Tên tệp không hợp lệ");
        byte[] contents=upload.getBytes();String hash=sha(contents);UUID id=UUID.randomUUID();
        int inserted=db.update("""
                insert into import_batch(id,project_id,owner_id,file_ref,file_hash,original_name,upload_key,status)
                values(?,?,?,?,?,?,?,'QUEUED') on conflict(project_id,owner_id,upload_key) do nothing
                """,id,p,actor,id,hash,name,k);
        if(inserted==0){
            var previous=db.queryForMap("select id,file_hash from import_batch where project_id=? and owner_id=? and upload_key=?",p,actor,k);
            if(!hash.equals(previous.get("file_hash")))throw error(409,"Khóa tải đã dùng cho nội dung khác");
            return view(find((UUID)previous.get("id"),false));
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
        jobs.add("extract/"+id,"EXTRACT",Map.of("batchId",id));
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
    @Transactional
    public Map<String,Object> edit(String bearer,UUID b,UUID row,JsonNode value,long revision){
        var batch=owned(bearer,b,true);revision(batch,revision);
        if(value==null || !value.isObject() || value.size()>64 || value.toString().length()>64000)throw error(422,"Dòng nháp không hợp lệ");
        if(db.update("update import_row set draft_data=?::jsonb,validation='[]',edited_by=? where id=? and batch_id=? and not confirmed",jobs.encode(value),batch.ownerId,row,b)==0)
            throw error(404,"Không tìm thấy dòng");
        db.update("update import_batch set revision=revision+1,last_error=null,updated_at=now() where id=?",b);
        return Map.of("rowId",row,"draftData",value,"validation",List.of(),"revision",revision+1);
    }
    @Transactional
    public Map<String,Object> merge(String bearer,UUID b,long revision,List<UUID> rowIds){
        var batch=owned(bearer,b,true);revision(batch,revision);
        if(rowIds==null || rowIds.size()<2) throw error(422,"Cần ít nhất 2 dòng để hợp nhất");
        var uniqueIds=new LinkedHashSet<>(rowIds);
        if(uniqueIds.size()<2) throw error(422,"Danh sách dòng hợp nhất bị trùng");
        var all=rows(b,0,5000);
        var byId=new LinkedHashMap<UUID,Row>();
        for(var r:all) byId.put(r.rowId(),r);
        var group=new ArrayList<Row>();
        for(UUID rowId:uniqueIds){
            Row r=byId.get(rowId);
            if(r==null || r.confirmed()) throw error(409,"Dòng không hợp lệ hoặc đã xác nhận");
            group.add(r);
        }
        Row primary=group.getFirst();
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
                String existing=merged.getOrDefault(k,"").strip();
                if(existing.isBlank()){
                    merged.put(k,val);
                } else if("characteristics".equals(k) && !existing.contains(val)){
                    merged.put(k,existing+" · "+val);
                }
            });
        }
        db.update("update import_row set draft_data=?::jsonb,validation='[]',edited_by=? where id=? and batch_id=? and not confirmed",
                jobs.encode(merged),batch.ownerId(),primary.rowId(),b);
        for(int i=1;i<group.size();i++){
            db.update("delete from import_row where id=? and batch_id=? and not confirmed",group.get(i).rowId(),b);
        }
        db.update("update import_batch set revision=revision+1,last_error=null,updated_at=now() where id=?",b);
        return Map.of("mergedRowId",primary.rowId(),"removedCount",group.size()-1,"revision",revision+1);
    }
    Map<String,Object> payload(Batch b,Collection<Row> rows){
        return Map.of("actorId",b.ownerId,"batchId",b.id,"revision",b.revision,"rows",rows.stream().map(r->Map.of("rowId",r.rowId,"draftData",r.draftData,"sourceLocator",r.sourceLocator)).toList());
    }
    @Transactional
    public JsonNode validate(String bearer,UUID id,long revision){
        var b=owned(bearer,id,true);revision(b,revision);
        return remote.imports(b.projectId,"validate",payload(b,rows(id,0,5000).stream().filter(r->!r.confirmed()).toList()),null,bearer);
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
        var rows=rows(id,0,5000).stream().filter(r->!r.confirmed() && ids.contains(r.rowId())).toList();
        if(ids.size()!=selected.size() || !rows.stream().map(Row::rowId).collect(java.util.stream.Collectors.toSet()).containsAll(ids))
            throw error(422,"Dòng không thuộc lô hoặc bị trùng");
        
        JsonNode result=remote.imports(b.projectId,"validate",payload(b,rows),null,bearer);
        if(!result.path("issues").isArray() || !result.path("issues").isEmpty())throw error(422,"Cần giải quyết lỗi trước xác nhận");
        db.update("update import_batch set status='CONFIRMING',last_error=null,updated_at=now() where id=?",id);
        jobs.add(jkey,"COMMIT",body);return view(find(id,false));
    }
    Runnable extract(UUID id)throws IOException{
        var b=find(id,false);var drafts=office.read(files.resolve(b.fileRef.toString()),b.name);
        return ()->{
            int n=0;
            for(var d:drafts){
                UUID rowId=UUID.randomUUID();
                var values=new LinkedHashMap<>(d.values());
                String code=values.get("identityKey");
                if(code==null || code.isBlank()){
                    values.put("identityKey","HS-"+rowId.toString().substring(0,8).toUpperCase(Locale.ROOT));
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
