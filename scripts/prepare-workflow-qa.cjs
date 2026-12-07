const fs=require('node:fs'),assert=require('node:assert/strict'),path=require('node:path');
const out=process.env.WORKFLOW_QA_OUTPUT;assert.ok(out&&path.isAbsolute(out),'WORKFLOW_QA_OUTPUT must be absolute outside repository');assert.ok(!path.resolve(out).startsWith(path.resolve(__dirname,'..')+path.sep),'Private fixture output must stay outside repository');
const base='http://127.0.0.1:8086/api',accounts=JSON.parse(fs.readFileSync(process.env.WORKFLOW_QA_ACCOUNTS,'utf8')).accounts;
const tokens={};
async function login(alias){const a=accounts.find(a=>a.alias===alias),r=await fetch(base+'/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email:a.email,password:a.password})});assert.equal(r.status,200,alias);tokens[alias]=(await r.json()).token;}
async function api(alias,path,method='GET',body,expected=200){const r=await fetch(base+'/'+path,{method,headers:{Authorization:'Bearer '+tokens[alias],...(body?{'Content-Type':'application/json'}:{})},...(body?{body:JSON.stringify(body)}:{})});assert.equal(r.status,expected,method+' '+path);const text=await r.text();return text?JSON.parse(text):null;}
(async()=>{for(const alias of ['pm','outsider','dev','admin'])await login(alias);
 const stamp=Date.now().toString(36).slice(-6).toUpperCase();
 const a=await api('pm','projects/create','POST',{projectName:'Workflow QA A',projectKey:'WA'+stamp});const b=await api('outsider','projects/create','POST',{projectName:'Workflow QA B',projectKey:'WB'+stamp});
 const statuses=await api('pm','issue-statuses'),todo=statuses.find(s=>s.statusCategory==='TO_DO'),done=statuses.find(s=>s.statusCategory==='DONE');assert.ok(todo&&done);
 const edge={fromStatusId:todo.statusId,toStatusId:done.statusId};
 const oldA=await api('pm',`projects/${a.projectId}/workflows/rules`),oldB=await api('outsider',`projects/${b.projectId}/workflows/rules`);
 const edgeA=oldA.find(r=>r.fromStatus.statusId===todo.statusId&&r.toStatus.statusId===done.statusId);if(edgeA)await api('pm',`projects/${a.projectId}/workflows/rules/${edgeA.ruleId}`,'DELETE',undefined,204);
 let edgeB=oldB.find(r=>r.fromStatus.statusId===todo.statusId&&r.toStatus.statusId===done.statusId);if(!edgeB)edgeB=await api('outsider',`projects/${b.projectId}/workflows/rules`,'POST',edge,201);
 const type=(await api('pm','issue-types'))[0];await api('pm',`projects/${a.projectId}/issue-types/${type.issueTypeId}?isDefault=true`,'POST');
 const issue=await api('pm','issues','POST',{projectId:a.projectId,issueTypeId:type.issueTypeId,summary:'Kiểm chứng workflow dự án',priority:'MEDIUM'},201);assert.equal(issue.statusId,todo.statusId);
 const values={base_url:base,token:tokens.pm,outsider_token:tokens.outsider,dev_token:tokens.dev,admin_token:tokens.admin,project_id:a.projectId,foreign_project_id:b.projectId,foreign_rule_id:edgeB.ruleId,from_id:todo.statusId,to_id:done.statusId,issue_id:issue.issueId};
 fs.mkdirSync(out+'/private',{recursive:true});fs.writeFileSync(out+'/private/qa.env.json',JSON.stringify({name:'Project workflow isolated local QA',values:Object.entries(values).map(([key,value])=>({key,value:String(value),enabled:true,type:key.includes('token')?'secret':'default'}))}));
 fs.writeFileSync(out+'/private/fixture.json',JSON.stringify({...values,pm_user_id:(await api('pm','account/context')).user.userId}));
 const root=path.resolve(__dirname,'../postman/collections/project-workflows-qa');fs.mkdirSync(root+'/.resources',{recursive:true});
 fs.writeFileSync(root+'/.resources/definition.yaml',JSON.stringify({$kind:'collection',name:'Project workflow local PostgreSQL QA',description:'Controlled writes to new loopback QA projects only.',auth:{type:'bearer',credentials:[{key:'token',value:'{{token}}'}]},scripts:[{type:'http:beforeRequest',language:'text/javascript',code:"if(pm.variables.get('base_url')!=='http://127.0.0.1:8086/api'){pm.execution.skipRequest();throw Error('Loopback QA required');}"}]},null,2));
 const generated=new Set();let n=0;function add(name,method,path,status,{body,script='',token}={}){n++;const item={$kind:'http-request',name,order:n*1000,method,url:'{{base_url}}/'+path,scripts:[{type:'beforeRequest',language:'text/javascript',code:"if(pm.variables.get('base_url')!=='http://127.0.0.1:8086/api'){pm.execution.skipRequest();throw Error('Loopback QA required');}"},{type:'afterResponse',language:'text/javascript',code:`pm.test('HTTP ${status}',()=>pm.response.to.have.status(${status}));\n`+script}]};if(body)item.body={type:'json',content:body};if(token)item.auth={type:'bearer',credentials:[{key:'token',value:token}]};const filename=String(n).padStart(2,'0')+'-'+name+'.request.yaml';generated.add(filename);fs.writeFileSync(root+'/'+filename,JSON.stringify(item,null,2));}
 const route='projects/{{project_id}}/workflows/rules',body='{"fromStatusId":{{from_id}},"toStatusId":{{to_id}}}';
 add('Create own project edge','POST',route,201,{body,script:"pm.test('correct project',()=>pm.expect(pm.response.json().projectId).eql(Number(pm.variables.get('project_id'))));pm.collectionVariables.set('rule_id',pm.response.json().ruleId);"});
 add('Duplicate edge rejected','POST',route,409,{body});
 add('Cross project permission denied','POST','projects/{{foreign_project_id}}/workflows/rules',403,{body});
 add('Forged foreign rule ID rejected','DELETE',route+'/{{foreign_rule_id}}',404);
 add('Current source allowed','GET','projects/{{project_id}}/workflows/allowed-transitions?currentStatusId={{from_id}}',200,{script:"pm.test('project edge present',()=>pm.expect(pm.response.json().some(s=>s.statusId===Number(pm.variables.get('to_id')))).true);"});
 add('Delete own edge','DELETE',route+'/{{rule_id}}',204);
 add('Repeated delete rejected','DELETE',route+'/{{rule_id}}',404);
 add('No template fallback','GET','projects/{{project_id}}/workflows/allowed-transitions?currentStatusId={{from_id}}',200,{script:"pm.test('deleted edge absent',()=>pm.expect(pm.response.json().some(s=>s.statusId===Number(pm.variables.get('to_id')))).false);"});
 add('Issue transition blocked','PUT','issues/{{issue_id}}/status?statusId={{to_id}}',400);
 add('Other project edge preserved','GET','projects/{{foreign_project_id}}/workflows/rules',200,{token:'{{outsider_token}}',script:"pm.test('B unaffected',()=>pm.expect(pm.response.json().some(r=>r.ruleId===Number(pm.variables.get('foreign_rule_id')))).true);"});
 add('Self edge invalid','POST',route,400,{body:'{"fromStatusId":{{from_id}},"toStatusId":{{from_id}}}'});
 add('Unknown status rejected','POST',route,404,{body:'{"fromStatusId":{{from_id}},"toStatusId":2147483647}'});
 add('Developer write denied','POST',route,403,{body,token:'{{dev_token}}'});
 add('Legacy unscoped transitions rejected','GET','workflows/allowed-transitions?currentStatusId={{from_id}}',400);
 add('Malformed project ID rejected','GET','projects/abc/workflows/rules',400);
 add('Malformed source ID rejected','GET','projects/{{project_id}}/workflows/allowed-transitions?currentStatusId=abc',400);
 add('Restore own project edge','POST',route,201,{body,script:"pm.collectionVariables.set('rule_id',pm.response.json().ruleId);"});
 add('Issue transition uses project edge','PUT','issues/{{issue_id}}/status?statusId={{to_id}}',200,{script:"pm.test('issue now complete',()=>pm.expect(pm.response.json().statusId).eql(Number(pm.variables.get('to_id'))));"});
 // Chỉ dọn request cũ của collection do script này sinh; không xóa thư mục hoặc fixture riêng.
 for(const filename of fs.readdirSync(root)){if(/^\d+-.*\.request\.yaml$/.test(filename)&&!generated.has(filename))fs.unlinkSync(path.join(root,filename));}
 console.log('Prepared two isolated QA projects and18 saved API checks; no production access');
})().catch(e=>{console.error(e.message);process.exitCode=1;});
