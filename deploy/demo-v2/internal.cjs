const assert=require('node:assert/strict');
// Chạy trong FE container sau cutover, trước mở public. Credential được cấp qua stdin riêng, chỉ giữ trong bộ nhớ.
(async()=>{const account=globalThis.demoAccount;assert.ok(account?.email&&account?.password);
 const base='http://backend:8080/api/';let token;
 async function call(route,body){const r=await fetch(base+route,{method:body?'POST':'GET',headers:{...(token?{Authorization:'Bearer '+token}:{}),...(body?{'Content-Type':'application/json'}:{})},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(30000)});assert.equal(r.status,200,'Internal API HTTP '+r.status);return r.json();}
 const pair=await call('auth/login',account);token=pair.token;assert.ok(token);const projects=await call('projects/getList');assert.equal(projects.length,2);
 for(const p of projects){const issues=await call(`projects/${p.projectId}/issues/search?size=100`);assert.equal(issues.totalItems,p.projectKey==='SHOP'?52:24);
  const sprints=await call('sprints/project/'+p.projectId);assert.equal(sprints.filter(s=>s.state==='ACTIVE').length,1);
  const active=sprints.find(s=>s.state==='ACTIVE'),report=await call(`sprints/${active.sprintId}/reports/summary`);assert.ok(report.baselineAvailable);assert.ok(report.current.remainingPoints>0);
 }
 await call('admin/overview');console.log('PASS private backend login, 76 issues, two active reports and admin overview before opening site');
})().catch(e=>{console.error(e.message);process.exitCode=1;});
