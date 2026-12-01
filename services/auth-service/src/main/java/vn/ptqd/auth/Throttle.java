package vn.ptqd.auth;

import java.util.concurrent.atomic.AtomicLong;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class Throttle {
    private final JdbcTemplate db;
    private final int limit;
    private final int seconds;
    private final AtomicLong nextCleanup = new AtomicLong();
    Throttle(JdbcTemplate db,@Value("${LOGIN_ATTEMPT_LIMIT:10}") int limit,@Value("${LOGIN_WINDOW_SECONDS:300}") int seconds){
        this.db=db; this.limit=limit; this.seconds=seconds;
        if(limit<1 || seconds<1) throw new IllegalArgumentException("Login throttle configuration");
    }
    void reserve(String key){
        long now=System.currentTimeMillis(), due=nextCleanup.get();
        if(now>=due && nextCleanup.compareAndSet(due,now+60_000)) {
            db.update("delete from login_attempt where window_start < now()-make_interval(secs => ?)", seconds);
        }
        var count=db.queryForObject("""
            insert into login_attempt(key_hash,failures,window_start) values(?,1,now())
            on conflict(key_hash) do update set
              failures=case when login_attempt.window_start < now()-make_interval(secs => ?) then 1 else least(login_attempt.failures+1,?) end,
              window_start=case when login_attempt.window_start < now()-make_interval(secs => ?) then now() else login_attempt.window_start end
            returning failures
            """,Integer.class,key,seconds,limit+1,seconds);
        if(count>limit) throw new Fault(429,"RATE_LIMIT","Vui lòng thử lại sau.");
    }
    void success(String key){ db.update("delete from login_attempt where key_hash=?",key); }
}
