package vn.ptqd.auth;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Service
class Accounts implements ApplicationRunner {
    private static final String VIEW="id,username,full_name as \"fullName\",email,phone,role,active,version";
    private final JdbcTemplate db;
    private final Sessions sessions;
    private final Environment env;
    private final RestClient project;
    Accounts(JdbcTemplate db,Sessions sessions,Environment env){
        this.db=db;this.sessions=sessions;this.env=env;
        var http=new SimpleClientHttpRequestFactory();
        http.setConnectTimeout(Duration.ofSeconds(2));
        http.setReadTimeout(Duration.ofSeconds(4));
        project=RestClient.builder().baseUrl(env.getProperty("PROJECT_URL","http://127.0.0.1:8082"))
            .requestFactory(http).defaultHeader("X-Service-Name","auth").build();
    }
    private String hash(String password){
        int min=env.getProperty("PASSWORD_MIN_LENGTH",Integer.class,8);
        boolean hasUpper=password!=null && password.codePoints().anyMatch(Character::isUpperCase);
        boolean hasSpecial=password!=null && password.codePoints().anyMatch(c->!Character.isLetterOrDigit(c) && !Character.isWhitespace(c));
        if(password==null || password.length()<min || password.getBytes(StandardCharsets.UTF_8).length>72 || !hasUpper || !hasSpecial)
            throw new Fault(422,"INVALID_INPUT","Mật khẩu phải có tối thiểu "+min+" ký tự (tối đa 72 byte), gồm ít nhất 1 chữ cái viết hoa và 1 ký tự đặc biệt.");
        return sessions.hashPassword(password);
    }
    @Override @Transactional public void run(ApplicationArguments ignored){
        
        db.execute("lock table account in share row exclusive mode");
        if(Boolean.TRUE.equals(db.queryForObject("select exists(select 1 from account)",Boolean.class))) return;
        bootstrap("DIRECTOR","Giám đốc");
        bootstrap("ADMIN","Quản trị viên");
    }
    private void bootstrap(String role,String fullName){
        String name=env.getProperty("BOOTSTRAP_"+role+"_USERNAME");
        String secret=env.getProperty("BOOTSTRAP_"+role+"_PASSWORD");
        if(name==null && secret==null) return;
        if(name==null || name.isBlank() || name.length()>160 || secret==null)
            throw new IllegalStateException("Bootstrap requires a valid username and password for "+role);
        UUID id=UUID.randomUUID();
        db.update("insert into account(id,username,password_hash,full_name,role) values(?,?,?,?,?)",id,name.trim(),hash(secret),fullName,role);
        sessions.audit(id,id,"BOOTSTRAP");
    }
    Map<String,Object> get(UUID id,Sessions.Actor actor){
        var rows=db.queryForList("select "+VIEW+" from account where id=? and (role='EMPLOYEE' or (role='DIRECTOR' and ?='ADMIN') or id=?)",id,actor.role(),actor.accountId());
        if(rows.isEmpty()) throw new Fault(404,"NOT_FOUND","Không tìm thấy tài khoản.");
        return rows.getFirst();
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> list(Sessions.Actor actor,String role,int page,int size,String search,String sort){
        if(page<0 || size<1 || size>200) throw Fault.invalid();
        boolean admin="ADMIN".equals(actor.role());
        String filterRole=role==null?(admin?"ALL":"EMPLOYEE"):role;
        if(!("EMPLOYEE".equals(filterRole) || admin && Set.of("ALL","DIRECTOR").contains(filterRole))) throw Fault.denied();
        String order=switch(sort){ case "fullName","fullName,asc"->"full_name asc";case "fullName,desc"->"full_name desc";case "username","username,asc"->"username asc";case "username,desc"->"username desc";default->throw Fault.invalid(); };
        String filter=" from account where role in ('DIRECTOR','EMPLOYEE') and (?='ALL' or role=?) and (strpos(lower(full_name),lower(?))>0 or strpos(lower(username),lower(?))>0)";
        return Map.of("items",db.queryForList("select "+VIEW+filter+" order by "+order+", id limit ? offset ?",filterRole,filterRole,search,search,size,(long)page*size),
           "page",page,"size",size,"total",db.queryForObject("select count(*)"+filter,Long.class,filterRole,filterRole,search,search));
    }
    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Map<String,Object> directory(int page,int size,String search){
        if(page<0 || size<1 || size>200) throw Fault.invalid();
        String q=search==null?"":search.strip();
        String filter=" from account where role='EMPLOYEE' and active=true and (strpos(lower(full_name),lower(?))>0 or strpos(lower(username),lower(?))>0)";
        return Map.of(
            "items",db.queryForList("select id,username,full_name as \"fullName\""+filter+" order by full_name asc, id limit ? offset ?",q,q,size,(long)page*size),
            "page",page,"size",size,"total",db.queryForObject("select count(*)"+filter,Long.class,q,q));
    }
    @Transactional public Map<String,Object> create(Sessions.Actor actor,Api.NewAccount input){
        if(!"EMPLOYEE".equals(input.role()) && !("ADMIN".equals(actor.role()) && "DIRECTOR".equals(input.role()))) throw Fault.denied();
        UUID id=UUID.randomUUID();
        db.update("insert into account(id,username,password_hash,full_name,email,phone,role) values(?,?,?,?,?,?,?)",id,input.username().trim(),hash(input.initialPassword()),input.fullName().trim(),input.email(),input.phone(),input.role());
        sessions.audit(actor.accountId(),id,"CREATE");
        return get(id,actor);
    }
    @Transactional public Map<String,Object> edit(Sessions.Actor actor,UUID id,Api.Edit input){
        get(id,actor);
        if(input.fullName()!=null && input.fullName().isBlank()) throw Fault.invalid();
        int rows=db.update("update account set full_name=coalesce(?,full_name),email=coalesce(?,email),phone=coalesce(?,phone),version=version+1,updated_at=now() where id=? and version=?",input.fullName(),input.email(),input.phone(),id,input.version());
        if(rows!=1) throw Fault.conflict();
        sessions.audit(actor.accountId(),id,"EDIT");
        return get(id,actor);
    }
    @Transactional public void reset(Sessions.Actor actor,UUID id,Api.Reset input){
        get(id,actor);
        int rows=db.update("update account set password_hash=?,auth_version=auth_version+1,version=version+1,updated_at=now() where id=? and version=?",hash(input.newPassword()),id,input.version());
        if(rows!=1) throw Fault.conflict();
        db.update("update auth_session set revoked_at=now() where account_id=? and revoked_at is null",id);
        sessions.audit(actor.accountId(),id,"RESET_PASSWORD");
    }
    @Transactional public Sessions.Grant changeOwnPassword(Sessions.Actor actor,Api.ChangePassword input){
        var rows=db.queryForList("select password_hash,version from account where id=? for update",actor.accountId());
        if(rows.isEmpty()) throw new Fault(404,"NOT_FOUND","Không tìm thấy tài khoản.");
        var current=rows.getFirst();
        if(!sessions.matchesPassword(input.currentPassword(),(String)current.get("password_hash")))
            throw new Fault(422,"INVALID_INPUT","Mật khẩu hiện tại không đúng.");
        int updated=db.update("update account set password_hash=?,auth_version=auth_version+1,version=version+1,updated_at=now() where id=? and version=?",hash(input.newPassword()),actor.accountId(),input.version());
        if(updated!=1) throw Fault.conflict();
        db.update("update auth_session set revoked_at=now() where account_id=? and revoked_at is null",actor.accountId());
        sessions.audit(actor.accountId(),actor.accountId(),"CHANGE_PASSWORD");
        return sessions.renewSession(actor.accountId());
    }
    @Transactional public Map<String,Object> status(Sessions.Actor actor,UUID id,Api.Status input,String requestId){
        if(input.active() || id.equals(actor.accountId())) throw Fault.denied();
        Map<String,Object> target=get(id,actor);
        Map<String,Object> state=db.queryForMap("select version,active from account where id=? for update",id);
        if(!input.version().equals(state.get("version"))) throw Fault.conflict();
        if(Boolean.FALSE.equals(state.get("active"))) return target;
        if("EMPLOYEE".equals(target.get("role"))) checkDeactivation(id,requestId);
        db.update("update account set active=false,version=version+1,auth_version=auth_version+1,updated_at=now() where id=?",id);
        db.update("update auth_session set revoked_at=now() where account_id=? and revoked_at is null",id);
        sessions.audit(actor.accountId(),id,"DEACTIVATE");
        return get(id,actor);
    }
    private void checkDeactivation(UUID id,String requestId){
        var key=env.getProperty("AUTH_SERVICE_KEY","");
        if(key.isBlank()) throw new Fault(503,"PROJECT_UNAVAILABLE","Chưa cấu hình kiểm tra phần việc.");
        try{
            var result=project.post().uri("/internal/v1/employees/{id}/deactivation-check",id)
                .header("X-Service-Key",key).header("X-Request-Id",requestId).retrieve().body(Deactivation.class);
            if(result==null) throw new Fault(503,"PROJECT_UNAVAILABLE","Chưa kiểm tra được phần việc.");
            if(!result.canDeactivate()) throw new Fault(409,"ACTIVE_WORK","Cần chuyển giao phần việc chưa hoàn thành trước khi vô hiệu hóa.");
        }catch(RestClientException e){throw new Fault(503,"PROJECT_UNAVAILABLE","Chưa kiểm tra được phần việc.");}
    }
    record Deactivation(boolean canDeactivate){}
}
