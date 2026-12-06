import assert from 'node:assert/strict';
import {randomBytes, randomUUID} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import {setTimeout as delay} from 'node:timers/promises';
import {document, spreadsheet} from '../fixtures/office.mjs';

const origin = process.env.PTQD_TEST_ORIGIN || 'http://127.0.0.1:8080';
const projectOrigin = process.env.PTQD_TEST_PROJECT_ORIGIN || 'http://127.0.0.1:8082';
const settings = process.env.PTQD_TEST_SETTINGS || new URL('../../work/local/settings.json', import.meta.url);
const config = JSON.parse((await readFile(settings, 'utf8')).replace(/^\uFEFF/, ''));
const tag = randomBytes(5).toString('hex');
const localPassword = () => randomBytes(24).toString('base64url') + 'A!';
const localId = () => randomUUID();
const scenarios = [];

async function request(path, options = {}) {
    const {method = 'GET', auth, body, expected = 200, key, bare = false} = options;
    const headers = new Headers();
    if (auth) headers.set('Authorization', 'Bearer ' + auth.accessToken);
    if (key) headers.set('Idempotency-Key', key);
    if (body && !(body instanceof FormData)) headers.set('Content-Type', 'application/json');
    const response = await fetch(origin + (bare ? '' : '/api/v1') + path, {
        method, headers, body: body instanceof FormData ? body : JSON.stringify(body),
        signal: AbortSignal.timeout(15000)
    });
    const payload = response.status === 204 ? null : await response.json().catch(() => null);
    const statuses = Array.isArray(expected) ? expected : [expected];
    assert.ok(statuses.includes(response.status),
        `${method} ${path}: HTTP ${response.status}, expected ${statuses.join('/')}, code ${payload?.code ?? '—'}, requestId ${payload?.requestId ?? '—'}`);
    return payload;
}

async function waitFor(task, ready, name, timeout = 45000) {
    const end = Date.now() + timeout;
    while (Date.now() < end) {
        const state = await task();
        if (state?.status === 'FAILED' || (state?.status === 'REVIEW' && state.error))
            throw Error(`${name}: ${state.error ?? state.status}`);
        if (ready(state)) return state;
        await delay(400);
    }
    throw Error(name + ' exceeded ' + timeout + ' ms');
}

async function scenario(name, fn) {
    await fn();
    scenarios.push(name);
    console.log('PASS ' + name);
}

const login = (username,password,expected=200) => request('/auth/login', {method:'POST',body:{username,password},expected});
const create = (auth, username, fullName, role, initialPassword, expected = 201) =>
    request('/accounts',{method:'POST',auth,body:{username,fullName,role,initialPassword},expected});
const letters = ['identityKey','fullName','address','locality','mapSheet','parcelNo','areaM2'];
const recordA = [tag+'A','Người thử A','Địa chỉ mẫu','Địa bàn thử','01','10','120.5'];
const recordB = [tag+'B','Người thử B','Địa chỉ mẫu','Địa bàn thử','01','11',''];
const recordC = [tag+'C','Người thử C','Địa chỉ mẫu','Địa bàn thử','01','12','20'];
const getBatch = (auth,id) => request('/imports/' + id,{auth});
const getRows = (auth,id) => request('/imports/' + id + '/rows',{auth}).then(r=>r.items);
const pollImport = (auth,batch,condition) => waitFor(()=>getBatch(auth,batch),condition,'import batch');

async function upload(auth, projectId, name, bytes, key=localId(), expected=202) {
    const form = new FormData();
    form.set('file', new Blob([bytes]), name);
    return request(`/projects/${projectId}/imports`,{auth,method:'POST',body:form,key,expected});
}
const confirm = (auth,id,revision,confirmedRowIds,key=localId(),expected=202) => request(
    `/imports/${id}/confirm`,{auth,method:'POST',body:{revision,confirmedRowIds},key,expected});

let director, admin, employee, coworker, employeeAccount, coworkerAccount;
let projectId, scheduleId, creatorMembership, coworkerMembership;
const employeeName = 'employee-' + tag;
let employeePassword = localPassword();

await scenario('Auth bootstrap, three roles, and confidential account management', async()=>{
    await request('/accounts',{expected:401});
    director = await login(config.BOOTSTRAP_DIRECTOR_USERNAME, config.BOOTSTRAP_DIRECTOR_PASSWORD);
    assert.equal(director.role,'DIRECTOR');
    admin = await login(config.BOOTSTRAP_ADMIN_USERNAME, config.BOOTSTRAP_ADMIN_PASSWORD);
    assert.equal(admin.role,'ADMIN');
    await create(director,'forbidden-'+tag,'Giám đốc thử','DIRECTOR',localPassword(),403);
    const coworkerPassword = localPassword();
    employeeAccount = await create(director,employeeName,'Nhân viên thử '+tag,'EMPLOYEE',employeePassword);
    coworkerAccount = await create(admin,'coworker-'+tag,'Đồng nghiệp thử '+tag,'EMPLOYEE',coworkerPassword);
    const anotherDirector = await create(admin,'director-'+tag,'Giám đốc thử '+tag,'DIRECTOR',localPassword());
    assert.equal(anotherDirector.role,'DIRECTOR');
    assert.equal(Object.keys(employeeAccount).some(key=>key.toLowerCase().includes('password')),false);
    employee = await login(employeeName,employeePassword);
    coworker = await login('coworker-'+tag,coworkerPassword);
    assert.equal(employee.role,'EMPLOYEE');
    assert.equal(employee.accountId,employeeAccount.id);
    await request('/accounts',{auth:employee,expected:403});
    const stale = await request('/accounts/'+employeeAccount.id,{method:'PATCH',auth:director,body:{version:employeeAccount.version,phone:'0000'}});
    await request('/accounts/'+employeeAccount.id,{method:'PATCH',auth:director,body:{version:employeeAccount.version,phone:'0001'},expected:409});
    const newPassword = localPassword();
    await request('/accounts/'+employeeAccount.id+'/reset-password',{method:'POST',auth:director,body:{version:stale.version,newPassword},expected:204});
    await request('/projects',{auth:employee,expected:401});
    employeePassword = newPassword;
    employee=await login(employeeName,employeePassword);
});

await scenario('Refresh rotates token and logout revokes current session', async()=>{
    const original=await login(employeeName,employeePassword);
    const body={refreshToken:original.refreshToken};
    const next=await request('/auth/refresh',{method:'POST',body});
    assert.notEqual(next.refreshToken,original.refreshToken);
    await request('/auth/refresh',{method:'POST',body,expected:401});
    await request('/auth/logout',{auth:next,method:'POST',expected:204});
    await request('/projects',{auth:next,expected:401});
});

await scenario('Project idempotency, duplicate code, membership, and role checks', async()=>{
    const key=localId();
    const identityKey='MVP-'+tag;
    const body={identityKey,name:'Dự án kiểm thử '+tag};
    const [created,retry]=await Promise.all(new Array(2).fill(null).map(() =>
        request('/projects',{auth:employee,method:'POST',body,key,expected:[200,201]})));
    assert.equal(retry.projectId,created.projectId);
    projectId=created.projectId;
    creatorMembership=created.membershipId;
    const replay=await request('/projects',{auth:employee,method:'POST',body,key});
    assert.equal(replay.projectId,projectId);
    await request('/projects',{auth:employee,method:'POST',body:{...body,name:'Tên khác'},key,expected:409});
    await request('/projects',{auth:employee,method:'POST',body,key:localId(),expected:409});
    await request('/projects',{auth:admin,expected:403});
    await request(`/projects/${projectId}/memberships/self`,{auth:coworker,method:'POST',body:{confirmationRef:'wrong'},expected:403});
    const joined=await request(`/projects/${projectId}/memberships/self`,{auth:coworker,method:'POST',body:{confirmationRef:identityKey},expected:201});
    coworkerMembership=joined.membershipId;
    const confirmMember=await request(`/projects/${projectId}/memberships/${joined.membershipId}/confirm`,{auth:director,method:'POST'});
    assert.equal(confirmMember.confirmed,true);
    const screen=await request('/projects?employeeId='+coworker.accountId,{auth:director});
    assert.ok(screen.items.some(p=>p.id===projectId));
});

await scenario('Schedule validation, rejection, approval and role boundaries', async()=>{
    const now=Date.now();
    const steps=Array.from({length:12},(_,i)=>({
        stepNo:i+1,
        startsAt:new Date(now+(i>=2?86400000:-172800000)).toISOString(),
        endsAt:new Date(now+(i===0?-86400000:172800000)).toISOString()
    }));
    const route=`/projects/${projectId}/schedule-draft`;
    await request(route,{auth:coworker,method:'PUT',body:{steps},expected:403});
    await request(route,{auth:employee,method:'PUT',body:{steps:steps.slice(0,11)},expected:[400,422]});
    const draft=await request(route,{auth:employee,method:'PUT',body:{steps},expected:[200,201]});
    scheduleId=draft.scheduleId;
    const flow=(verb,body,auth,expected=200)=>request(`/schedules/${scheduleId}/${verb}`,{auth,method:'POST',body,expected});
    const submitted=await flow('submit',{version:draft.version},employee);
    await flow('approve',{version:submitted.version},employee,403);
    await flow('reject',{version:submitted.version},director,422);
    const rejected=await flow('reject',{version:submitted.version,reason:'Dữ liệu giả lập'},director);
    assert.equal(rejected.status,'REJECTED');
    const revised=await request(route,{auth:employee,method:'PUT',body:{scheduleId,version:rejected.version,steps}});
    const resubmitted=await flow('submit',{version:revised.version},employee);
    await flow('approve',{version:submitted.version},director,409);
    const approved=await flow('approve',{version:resubmitted.version},director);
    assert.equal(approved.status,'APPROVED');
    assert.equal(approved.steps.length,12);
    await request(route,{auth:employee,method:'PUT',body:{scheduleId,version:approved.version,steps},expected:409});
});

await scenario('POI XLSX extraction, edition, atomic partial confirmation and deduplication', async()=>{
    const key=localId();
    const bytes=spreadsheet([letters,recordA,recordB]);
    const uploaded=await upload(employee,projectId,'mvp.xlsx',bytes,key);
    const id=uploaded.batchId;
    const batch=await pollImport(employee,id,b=>b.status==='REVIEW');
    await getBatch(coworker,id).then(()=>assert.fail('Another employee read a private batch'),err=>{
        assert.match(err.message,/HTTP 404/);
    });
    const same=await upload(employee,projectId,'mvp.xlsx',bytes,key);
    assert.equal(same.batchId,id);
    await upload(employee,projectId,'mvp.xlsx',spreadsheet([letters,recordC]),key,409);
    await upload(employee,projectId,'invalid.xlsx',Buffer.from('invalid'),localId(),415);
    const [a,b]=await getRows(employee,id);
    assert.equal(a.sourceLocator.identityKey,'DuLieu!A2');
    assert.equal(b.draftData.identityKey,recordB[0]);
    const edited=await request(`/imports/${id}/rows/${b.rowId}`,{auth:employee,method:'PATCH',
        body:{revision:batch.revision,draftData:{...b.draftData,areaM2:'25.25'}}});
    const checks=await request(`/imports/${id}/validate`,{auth:employee,method:'POST',body:{revision:edited.revision}});
    assert.equal(checks.issues.length,0);
    const receiptKey=localId();
    await confirm(employee,id,edited.revision,[a.rowId],receiptKey);
    const partial=await pollImport(employee,id,s=>s.status==='REVIEW' && s.revision>edited.revision);
    assert.deepEqual((await getRows(employee,id)).map(r=>r.confirmed),[true,false]);
    await confirm(employee,id,edited.revision,[a.rowId],receiptKey);
    await confirm(employee,id,partial.revision,[a.rowId],localId(),422);
    await confirm(employee,id,partial.revision,[b.rowId]);
    await pollImport(employee,id,s=>s.status==='CONFIRMED');
    assert.deepEqual((await getRows(employee,id)).map(r=>r.confirmed),[true,true]);
    const rival=await upload(coworker,projectId,'rival.xlsx',spreadsheet([letters,recordA]));
    const ready=await pollImport(coworker,rival.batchId,s=>s.status==='REVIEW');
    const issues=await request(`/imports/${ready.batchId}/validate`,{auth:coworker,method:'POST',body:{revision:ready.revision}});
    assert.equal(issues.issues[0].code,'ALREADY_ASSIGNED');
});

await scenario('POI DOCX extraction and source records', async()=>{
    const output=await upload(employee,projectId,'mvp.docx',document([letters,recordC]));
    const batch=await pollImport(employee,output.batchId,s=>s.status==='REVIEW');
    const [row]=await getRows(employee,batch.batchId);
    assert.equal(row.sourceLocator.identityKey,'table/1/row/2/cell/1');
    assert.equal(row.draftData.identityKey,recordC[0]);
    await confirm(employee,batch.batchId,batch.revision,[row.rowId]);
    await pollImport(employee,batch.batchId,s=>s.status==='CONFIRMED');
});

await scenario('Step availability, outcome revisions, area and statistics', async()=>{
    const project=`/projects/${projectId}`;
    const one=project+'/steps/1/citizens';
    const two=project+'/steps/2/citizens';
    const before=await request(one,{auth:employee});
    assert.equal(before.items.length,3);
    const a=before.items.find(c=>c.fullName===recordA[1]);
    assert.equal(Number(a.totalAreaM2),120.5);
    const pc=a.projectCitizenId ?? a.id;
    const update=one+'/'+pc+'/result';
    const version=a.resultVersion ?? 0;
    const cutoff=new Date().toISOString();
    await delay(30);
    await request(update,{auth:director,method:'PUT',body:{status:'GREEN',version},expected:403});
    await request(update,{auth:coworker,method:'PUT',body:{status:'GREEN',version},expected:[403,404]});
    await request(update,{auth:employee,method:'PUT',body:{status:'RED',version},expected:[400,422]});
    await request(update,{auth:employee,method:'PUT',body:{status:'GREEN',version},expected:[200,201]});
    await request(update,{auth:employee,method:'PUT',body:{status:'RED',note:'Ghi chú thử',version},expected:409});
    assert.equal((await request(two,{auth:employee})).items.find(c=>(c.projectCitizenId??c.id)===pc).status,'GRAY');
    await request(project+'/steps/3/citizens',{auth:employee,expected:[403,409,422]});
    const progress=await request(project+'/steps',{auth:employee});
    assert.equal(progress.steps.length,12);
    const aggregate=await request('/statistics/projects',{auth:director});
    assert.ok(Array.isArray(aggregate.items));
    await request('/statistics/employees',{auth:employee,expected:403});
    const byEmployee=await request('/statistics/employees?employeeId='+employee.accountId,{auth:director});
    assert.equal(byEmployee.items[0].projectCount,1);
    assert.ok(Math.abs(Number(byEmployee.items[0].completionRate)-100/36)<0.001);
    const scoped=project+'/assignments?employeeId='+employee.accountId;
    assert.equal((await request(scoped,{auth:director})).total,3);
    await request(scoped,{auth:employee,expected:403});
    const query=new URLSearchParams({
        periodStart:new Date(Date.parse(cutoff)-86400000).toISOString(),periodEnd:cutoff,cutoff
    });
    const snapshotResponse=await fetch(projectOrigin+'/internal/v1/progress/weekly-snapshot?'+query,{
        headers:{'X-Service-Name':'drs','X-Service-Key':config.DRS_SERVICE_KEY},signal:AbortSignal.timeout(15000)
    });
    assert.equal(snapshotResponse.status,200);
    const snapshot=await snapshotResponse.json();
    const oldProject=snapshot.projects.find(p=>p.projectId===projectId);
    assert.equal(oldProject.steps[0].total,3);
    assert.equal(oldProject.steps[0].green,0);
});

await scenario('Weekly report snapshot and internal notifications have recipient isolation', async()=>{
    await request('/reports/weekly',{auth:employee,expected:403});
    const employeeNotices=await request('/notifications',{auth:employee});
    assert.ok(employeeNotices.items.some(n=>n.type==='SCHEDULE_APPROVED' && n.payload.projectId===projectId));
    assert.ok(employeeNotices.items.every(n=>n.type!=='WEEKLY'));
    const reports=await waitFor(()=>request('/reports/weekly',{auth:director}),p=>p.items.length>0,'weekly report',90000);
    const report=await request('/reports/weekly/'+reports.items[0].id,{auth:director});
    assert.ok(Array.isArray(report.snapshot.projects));
    const readAgain=await request('/reports/weekly/'+report.id,{auth:director});
    assert.deepEqual(readAgain.snapshot,report.snapshot);
    const notices=await request('/notifications',{auth:director});
    const weekly=notices.items.find(n=>n.type==='WEEKLY' && n.payload.reportId===report.id);
    assert.ok(weekly);
    await request('/notifications/'+weekly.id+'/read',{auth:employee,method:'PATCH',body:{read:true},expected:404});
    const receipt=await request('/notifications/'+weekly.id+'/read',{auth:director,method:'PATCH',body:{read:true}});
    assert.ok(receipt.readAt);
    const lateDirectorName='late-director-'+tag;
    const lateDirectorPassword=localPassword();
    await create(admin,lateDirectorName,'Người nhận thử '+tag,'DIRECTOR',lateDirectorPassword);
    const lateDirector=await login(lateDirectorName,lateDirectorPassword);
    await request('/reports/weekly/'+report.id,{auth:lateDirector,expected:404});
    await request('/notifications/'+weekly.id+'/read',{auth:lateDirector,method:'PATCH',body:{read:true},expected:404});
    await request('/internal/v1/accounts/directors',{auth:director,bare:true,expected:[403,404]});
});

await scenario('Overdue alert, transfer and safe account deactivation', async()=>{
    const alerts=await waitFor(()=>request('/notifications',{auth:director}),p=>p.items.some(
        n=>n.type==='OVERDUE' && n.payload.projectId===projectId && n.payload.employeeId===employee.accountId), 'overdue alert',90000);
    const event=alerts.items.find(n=>n.type==='OVERDUE' && n.payload.projectId===projectId && n.payload.employeeId===employee.accountId);
    assert.equal(Number(event.payload.stepNo),1);
    assert.equal(Number(event.payload.target),100);
    const account=(await request('/accounts?search='+employeeName,{auth:director})).items.find(a=>a.id===employeeAccount.id);
    assert.ok(account);
    const statusPath='/accounts/'+employeeAccount.id+'/status';
    const statusBody={version:account.version,active:false};
    await request(statusPath,{auth:director,method:'PATCH',body:statusBody,expected:409});
    const path=`/projects/${projectId}/steps/1/citizens`;
    const records=(await request(path,{auth:employee})).items;
    for (const row of records) {
        const pc=row.projectCitizenId ?? row.id;
        const move=await request(`/projects/${projectId}/citizens/${pc}/transfer`,{auth:director,method:'POST',
            body:{fromMembershipId:creatorMembership,toMembershipId:coworkerMembership}});
        assert.equal(move.membershipId,coworkerMembership);
    }
    const nowCoworker=await request(path,{auth:coworker});
    assert.equal(nowCoworker.items.length,records.length);
    assert.equal(nowCoworker.items.find(row=>row.fullName===recordA[1]).status,'GREEN');
    const disabled=await request(statusPath,{auth:director,method:'PATCH',body:statusBody});
    assert.equal(disabled.active,false);
    await request('/projects',{auth:employee,expected:401});
    await login(employeeName,employeePassword,401);
});

console.log(`PASSED ${scenarios.length} integration scenarios through the Gateway.`);
