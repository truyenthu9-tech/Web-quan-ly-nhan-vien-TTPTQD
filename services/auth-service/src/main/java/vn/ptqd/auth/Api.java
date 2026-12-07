package vn.ptqd.auth;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.*;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
class Api {
    record Login(@NotBlank @Size(max=160) String username,@NotBlank @Size(max=72) String password){}
    record Refresh(@NotBlank @Size(max=512) String refreshToken){}
    record Verify(@Size(max=8192) String token,UUID accountId){}
    record NewAccount(@NotBlank @Size(max=160) String username,@NotBlank @Size(max=200) String fullName,@Email @Size(max=320) String email,@Size(max=40) String phone,@NotBlank String role,@NotBlank @Size(max=72) String initialPassword){}
    record Edit(@Size(max=200) String fullName,@Email @Size(max=320) String email,@Size(max=40) String phone,@NotNull @Positive Long version){}
    record Reset(@NotBlank @Size(max=72) String newPassword,@Positive @NotNull Long version){}
    record ChangePassword(@NotBlank @Size(max=72) String currentPassword,@NotBlank @Size(max=72) String newPassword,@Positive @NotNull Long version){}
    record Status(@NotNull Boolean active,@Positive @NotNull Long version){}
    private final Sessions sessions;
    private final Accounts accounts;
    private final JdbcTemplate db;
    private final Throttle throttle;
    Api(Sessions sessions,Accounts accounts,JdbcTemplate db,Throttle throttle){this.sessions=sessions;this.accounts=accounts;this.db=db;this.throttle=throttle;}
    @PostMapping("/api/v1/auth/login") Sessions.Grant login(@Valid @RequestBody Login input){
        String key=Sessions.digest(input.username().trim().toLowerCase(Locale.ROOT));
        throttle.reserve(key);
        if(input.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72) throw Fault.unauthorized();
        var grant=sessions.login(input.username(),input.password());
        throttle.success(key);return grant;
    }
    @PostMapping("/api/v1/auth/refresh") Sessions.Grant refresh(@Valid @RequestBody Refresh input){return sessions.refresh(input.refreshToken());}
    @PostMapping("/api/v1/auth/logout") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void logout(@AuthenticationPrincipal Sessions.Actor actor){sessions.logout(actor);}
    @PostMapping("/internal/v1/auth/verify") Map<String,Object> verify(@Valid @RequestBody Verify input,@AuthenticationPrincipal String caller){
        if ((input.token()==null)==(input.accountId()==null)) throw Fault.invalid();
        if(input.accountId()!=null){
            if(!caller.equals("project")) throw Fault.denied();
            var rows=db.queryForList("select id as \"accountId\",role,active,false as \"sessionValid\" from account where id=? and role='EMPLOYEE'",input.accountId());
            if(rows.isEmpty()) throw Fault.unauthorized();
            return rows.getFirst();
        }
        var actor=sessions.verify(input.token());
        return Map.of("accountId",actor.accountId(),"role",actor.role(),"active",true,"sessionValid",true);
    }
    @GetMapping("/internal/v1/accounts/directors") List<Map<String,Object>> directors(){return db.queryForList("select id from account where role='DIRECTOR' and active order by id");}
    @GetMapping("/internal/v1/accounts/employee-names")
    List<Map<String,Object>> employeeNames(@RequestParam UUID id){
        return db.queryForList("select id,full_name as \"fullName\" from account where id=? and role='EMPLOYEE'",id);
    }
    @GetMapping("/api/v1/accounts") Map<String,Object> list(@AuthenticationPrincipal Sessions.Actor actor,@RequestParam(required=false) String role,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String search,@RequestParam(defaultValue="fullName") String sort){
        
        return accounts.list(actor,role,page,size,search,sort);
    }
    @GetMapping("/api/v1/accounts/employees") Map<String,Object> employees(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="") String search){
        return accounts.directory(page,size,search);
    }
    @GetMapping("/api/v1/accounts/me") Map<String,Object> me(@AuthenticationPrincipal Sessions.Actor a){return accounts.get(a.accountId(),a);}
    @PatchMapping("/api/v1/accounts/me") Map<String,Object> editMe(@AuthenticationPrincipal Sessions.Actor a,@Valid @RequestBody Edit input){return accounts.edit(a,a.accountId(),input);}
    @PostMapping("/api/v1/accounts/me/password") Sessions.Grant changePassword(@AuthenticationPrincipal Sessions.Actor a,@Valid @RequestBody ChangePassword input){return accounts.changeOwnPassword(a,input);}
    @PostMapping("/api/v1/accounts") @ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    Map<String,Object> create(@AuthenticationPrincipal Sessions.Actor a,@Valid @RequestBody NewAccount input){return accounts.create(a,input);}
    @PatchMapping("/api/v1/accounts/{id}") Map<String,Object> edit(@AuthenticationPrincipal Sessions.Actor a,@PathVariable UUID id,@Valid @RequestBody Edit input){return accounts.edit(a,id,input);}
    @PostMapping("/api/v1/accounts/{id}/reset-password") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    void reset(@AuthenticationPrincipal Sessions.Actor a,@PathVariable UUID id,@Valid @RequestBody Reset input){accounts.reset(a,id,input);}
    @PatchMapping("/api/v1/accounts/{id}/status")
    Map<String,Object> status(@AuthenticationPrincipal Sessions.Actor a,@PathVariable UUID id,
            @Valid @RequestBody Status input,@RequestAttribute String requestId){return accounts.status(a,id,input,requestId);}
}

@RestControllerAdvice
class Errors {
    @ExceptionHandler(Fault.class) ResponseEntity<?> fault(Fault f,HttpServletRequest req){
        return ResponseEntity.status(f.status).body(Security.body((String)req.getAttribute("requestId"),f.code,f.getMessage()));
    }
    @ExceptionHandler(DuplicateKeyException.class) ResponseEntity<?> duplicate(HttpServletRequest req){return fault(Fault.conflict(),req);}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid(HttpServletRequest req){return fault(new Fault(400,"BAD_REQUEST","Kiểm tra dữ liệu yêu cầu."),req);}
    @ExceptionHandler(DataAccessException.class) ResponseEntity<?> db(HttpServletRequest req){return fault(new Fault(503,"DATABASE_UNAVAILABLE","Dịch vụ dữ liệu tạm thời không khả dụng."),req);}
}
