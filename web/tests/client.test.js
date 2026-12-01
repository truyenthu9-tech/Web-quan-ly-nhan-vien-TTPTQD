import test from 'node:test';
import assert from 'node:assert/strict';
import {api,current,params,setSession} from '../src/api/client.js';

const grant={accountId:'A1',role:'EMPLOYEE',accessToken:'old',refreshToken:'old-refresh'};

test('query parameters omit empty fields and encode Vietnamese text',()=>{
  assert.equal(params({role:'',page:0,active:false,name:'Nguyễn An',empty:null}),'?page=0&active=false&name=Nguy%E1%BB%85n+An');
});

test('concurrent 401 responses share refresh and retry with new access token',async t=>{
  setSession(grant);
  let refreshes=0;
  t.mock.method(globalThis,'fetch',async (url,options)=>{
    if(url.endsWith('/auth/refresh')){
      refreshes++;
      assert.deepEqual(JSON.parse(options.body),{refreshToken:'old-refresh'});
      return Response.json({accessToken:'new',refreshToken:'new-refresh'});
    }
    return options.headers.get('Authorization')==='Bearer new'?Response.json({items:[]}):Response.json({}, {status:401});
  });
  const results=await Promise.all([api('/projects'),api('/projects')]);
  assert.deepEqual(results,[{items:[]},{items:[]}]);
  assert.equal(refreshes,1);
  assert.equal(current().refreshToken,'new-refresh');
  setSession(null);
});

test('an authorization failure preserves status and request ID',async t=>{
  t.mock.method(globalThis,'fetch',async()=>Response.json({message:'Từ chối',requestId:'test-id'},{status:403}));
  await assert.rejects(api('/projects'),{message:'Từ chối',status:403,requestId:'test-id'});
});
