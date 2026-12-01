import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {randomUUID} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {performance} from 'node:perf_hooks';
import {setTimeout as wait} from 'node:timers/promises';

const config=JSON.parse(await readFile(new URL('../../work/local/settings.json',import.meta.url),'utf8'));
const origin='http://127.0.0.1:8080';
const pg=process.env.PTQD_PSQL||'C:/Program Files/PostgreSQL/18/bin/psql.exe';
const sql=statement=>execFileSync(pg,['-X','-qAt','-v','ON_ERROR_STOP=1','-h','127.0.0.1','-p',String(config.PG_PORT),'-d','ptqd_drs','-U',config.DRS_DB_USER,'-c',statement],{
 encoding:'utf8',env:{...process.env,PGPASSWORD:config.DRS_DB_PASSWORD}
}).trim();

const first=randomUUID(), last=randomUUID();
try{
 const maxAttempts=Number(process.env.DRS_JOB_MAX_ATTEMPTS||5);
 assert.ok(Number.isInteger(maxAttempts)&&maxAttempts>=1&&maxAttempts<=20);
 sql(`INSERT INTO job(id,job_key,job_type,payload,status,attempts,lease_owner,lease_until)
  VALUES ('${first}','test/${first}','OVERDUE','{"asOf":"2000-01-01T00:00:00Z"}','RUNNING',0,'${last}',now()-interval '1 minute'),
         ('${last}','test/${last}','OVERDUE','{"asOf":"2000-01-01T00:00:00Z"}','RUNNING',${maxAttempts},'${first}',now()-interval '1 minute')`);
 const deadline=Date.now()+10000;
 let status;
 do {
   await wait(350);
   status=sql(`SELECT status||'|'||attempts||'|'||coalesce(last_error,'') FROM job WHERE id IN ('${first}','${last}') ORDER BY job_key`);
 } while(Date.now()<deadline && !status.includes('SUCCEEDED'));
 assert.ok(status.includes('SUCCEEDED|1|'),status);
 assert.ok(status.includes('FAILED|'+maxAttempts+'|LEASE_EXHAUSTED'),status);
 console.log('PASS DRS reclaims expired lease and terminates an exhausted lease');
} finally {
 sql(`DELETE FROM job WHERE id IN ('${first}','${last}') AND job_key IN ('test/${first}','test/${last}')`);
}

const login=await fetch(origin+'/api/v1/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},
 body:JSON.stringify({username:config.BOOTSTRAP_DIRECTOR_USERNAME,password:config.BOOTSTRAP_DIRECTOR_PASSWORD})});
assert.equal(login.status,200);
const {accessToken}=await login.json();
const auth={Authorization:'Bearer '+accessToken};
const endpoints=['/accounts?role=EMPLOYEE&size=20','/statistics/projects?size=20','/statistics/employees?size=20','/reports/weekly?size=20'];
async function measure(i){
 const start=performance.now();
 const r=await fetch(origin+'/api/v1'+endpoints[i%endpoints.length],{headers:auth,signal:AbortSignal.timeout(10000)});
 assert.equal(r.status,200);
 await r.json();
 return performance.now()-start;
}
await Promise.all(endpoints.map((_,i)=>measure(i)));
const start=performance.now();
let timings=[];
for(let batch=0;batch<10;batch++) timings.push(...await Promise.all(Array.from({length:8},(_,i)=>measure(i))));
const duration=performance.now()-start;
timings.sort((a,b)=>a-b);
const health=await Promise.all([8080,8081,8082,8083,5173].map(port=>fetch('http://127.0.0.1:'+port+(port===5173?'/':'/actuator/health'))));
assert.ok(health.every(x=>x.ok));
await fetch(origin+'/api/v1/auth/logout',{method:'POST',headers:auth});
console.log('PASS health and synthetic load. Requests='+timings.length+' concurrency=8 p95_ms='+timings[Math.ceil(timings.length*.95)-1].toFixed(1)+' requests_per_second='+(timings.length*1000/duration).toFixed(1));
