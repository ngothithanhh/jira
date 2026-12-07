const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
// Chỉ tạo dữ liệu trên QA loopback đã biết; credential và token phải ở ngoài repository.
const base='http://127.0.0.1:8086/api',out=process.env.TYPES_QA_OUTPUT;
assert.ok(out&&path.isAbsolute(out)&&!path.resolve(out).startsWith(path.resolve(__dirname,'..')+path.sep));
const accounts=JSON.parse(fs.readFileSync(process.env.TYPES_QA_ACCOUNTS,'utf8')).accounts,tokens={};
async function api(actor,route,method='GET',body,status=200){const r=await fetch(base+'/'+route,{method,headers:{Authorization:'Bearer '+tokens[actor],...(body?{'Content-Type':'application/json'}:{})},...(body?{body:JSON.stringify(body)}:{})});assert.equal(r.status,status,method+' '+route);const t=await r.text();return t?JSON.parse(t):null;}
(async()=>{
 for(const alias of ['pm','outsider','dev','admin']){const a=accounts.find(a=>a.alias===alias);const r=await fetch(base+'/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email:a.email,password:a.password})});assert.equal(r.status,200,alias);tokens[alias]=(await r.json()).token;}
 const stamp=Date.now().toString(36).slice(-6).toUpperCase();
 const project=await api('pm','projects/create','POST',{projectName:'Danh mục chung QA',projectKey:'TY'+stamp});
 const foreign=await api('outsider','projects/create','POST',{projectName:'Dự án độc lập QA',projectKey:'TZ'+stamp});
 const catalog=await api('admin','issue-types'),task=catalog.find(t=>t.typeName.trim().toLowerCase()==='task');assert.ok(task);
 const extra=await api('admin','issue-types','POST',{typeName:'QA loại dùng chung '+stamp});
 const values={base_url:base,project_id:project.projectId,foreign_project_id:foreign.projectId,task_id:task.issueTypeId,extra_id:extra.issueTypeId,token:tokens.pm,outsider_token:tokens.outsider,admin_token:tokens.admin};
 fs.mkdirSync(out+'/private',{recursive:true});fs.writeFileSync(out+'/private/fixture.json',JSON.stringify({...values,origin:'http://127.0.0.1:3136'}));
 fs.writeFileSync(out+'/private/qa.env.json',JSON.stringify({name:'Shared types isolated local QA',values:Object.entries(values).map(([key,value])=>({key,value:String(value),enabled:true,type:key.includes('token')?'secret':'default'}))}));
 const root=path.resolve(__dirname,'../postman/collections/shared-issue-types-qa');fs.mkdirSync(root+'/.resources',{recursive:true});
 const guard="if(pm.variables.get('base_url')!=='http://127.0.0.1:8086/api'){pm.execution.skipRequest();throw Error('Loopback QA required');}";
 fs.writeFileSync(root+'/.resources/definition.yaml',JSON.stringify({$kind:'collection',name:'Shared issue types local PostgreSQL QA',description:'Creates only new local QA fixtures; no real mail.',auth:{type:'bearer',credentials:[{key:'token',value:'{{token}}'}]},scripts:[{type:'http:beforeRequest',language:'text/javascript',code:guard}]},null,2));
 let n=0;function add(name,method,route,status,{body,script='',token}={}){n++;const item={$kind:'http-request',name,order:n*1000,method,url:'{{base_url}}/'+route,scripts:[{type:'beforeRequest',language:'text/javascript',code:guard},{type:'afterResponse',language:'text/javascript',code:`pm.test('HTTP ${status}',()=>pm.response.to.have.status(${status}));\n`+script}]};if(body)item.body={type:'json',content:body};if(token)item.auth={type:'bearer',credentials:[{key:'token',value:token}]};fs.writeFileSync(root+'/'+String(n).padStart(2,'0')+'.request.yaml',JSON.stringify(item,null,2));}
 const types='projects/{{project_id}}/issue-types';
 add('All catalog types without assignment','GET',types,200,{script:"const rows=pm.response.json();pm.test('Task only default',()=>pm.expect(rows.filter(t=>t.default).map(t=>t.issueTypeId)).eql([Number(pm.variables.get('task_id'))]));pm.test('New catalog type available',()=>pm.expect(rows.some(t=>t.issueTypeId===Number(pm.variables.get('extra_id')))).true);"});
 add('Other project same catalog','GET','projects/{{foreign_project_id}}/issue-types',200,{token:'{{outsider_token}}',script:"pm.test('Shared new type',()=>pm.expect(pm.response.json().some(t=>t.issueTypeId===Number(pm.variables.get('extra_id')))).true);"});
 add('Foreign project denied','GET','projects/{{foreign_project_id}}/issue-types',403);
 for(const [method,route]of [['POST',types+'/{{task_id}}'],['PUT',types+'/{{extra_id}}/default'],['DELETE',types+'/{{task_id}}']])add('Retired '+method,method,route,410);
 add('Foreign retired write denied','POST','projects/{{foreign_project_id}}/issue-types/{{task_id}}',403);
 add('Task cannot rename','PUT','issue-types/{{task_id}}',409,{token:'{{admin_token}}',body:'{"typeName":"Renamed Task"}'});
 add('Task cannot delete','DELETE','issue-types/{{task_id}}',409,{token:'{{admin_token}}'});
 add('Task duplicate rejected','POST','issue-types',409,{token:'{{admin_token}}',body:'{"typeName":" task "}'});
 add('Task name reserved','PUT','issue-types/{{extra_id}}',409,{token:'{{admin_token}}',body:'{"typeName":"TASK"}'});
 add('PM cannot mutate global catalog','DELETE','issue-types/{{extra_id}}',403);
 add('Create issue without project assignment','POST','issues',201,{body:'{"projectId":{{project_id}},"issueTypeId":{{extra_id}},"summary":"QA shared catalog issue","priority":"MEDIUM"}',script:"const row=pm.response.json();pm.test('Selected type saved',()=>pm.expect(row.issueTypeId).eql(Number(pm.variables.get('extra_id'))));pm.collectionVariables.set('issue_id',row.issueId);pm.collectionVariables.set('issue_version',row.version);"});
 add('Used type deletion protected','DELETE','issue-types/{{extra_id}}',409,{token:'{{admin_token}}'});
 add('Read created issue','GET','issues/{{issue_id}}',200,{script:"pm.test('Existing type preserved',()=>pm.expect(pm.response.json().issueTypeId).eql(Number(pm.variables.get('extra_id'))));"});
 console.log('Prepared new isolated QA projects and 15 saved API requests; secrets remain local');
})().catch(e=>{console.error(e.message);process.exitCode=1;});
