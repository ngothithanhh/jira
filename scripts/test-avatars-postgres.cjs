// Chỉ chạy trên PostgreSQL QA loopback đã seed; không nhận URL production và không in credential/Base64.
const fs=require('node:fs'),cp=require('node:child_process'),assert=require('node:assert/strict'),path=require('node:path');
const base='http://127.0.0.1:8086/api',psql=process.env.PSQL_BIN||'C:/Program Files/PostgreSQL/18/bin/psql.exe';
const config=JSON.parse(fs.readFileSync(process.env.AVATAR_QA_FIXTURE,'utf8')),id=config.dev_id,token=config.dev_token;
assert.equal(config.base_url,base);assert.ok(Number.isInteger(id)&&id>0);
function sql(text){return cp.execFileSync(psql,['-X','-w','-h','127.0.0.1','-p','55433','-U','regression','-d','scrum_move_qa','-At','-v','ON_ERROR_STOP=1','-c',text],{encoding:'utf8',windowsHide:true}).trim();}
const guard="DO $$ BEGIN IF current_database()<>'scrum_move_qa' OR current_user<>'regression' THEN RAISE EXCEPTION 'Wrong QA database'; END IF; END $$;";
async function api(route,method='GET',body){return fetch(base+'/'+route,{method,headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},...(body?{body:JSON.stringify(body)}:{})});}
const images=['avatar-one.jpg','avatar-two.jpg'].map(name=>'data:image/jpeg;base64,'+fs.readFileSync(path.join(__dirname,'fixtures',name)).toString('base64'));
(async()=>{sql(guard);const before=await (await api('users/'+id+'/avatar')).json();assert.equal(before.avatarBase64,null,'Controlled QA user must start with initials');const authBefore=sql('SELECT auth_version FROM users WHERE user_id='+id),auditBefore=Number(sql("SELECT count(*) FROM audit_logs WHERE user_id="+id+" AND action='UPDATE_AVATAR'"));
 const results=await Promise.all(images.map(imageBase64=>api('account/avatar','PUT',{imageBase64,expectedVersion:before.version})));
 assert.deepEqual(results.map(r=>r.status).sort(),[200,409]);const after=await (await api('users/'+id+'/avatar')).json();assert.equal(after.version,before.version+1);assert.equal(Number(sql("SELECT count(*) FROM audit_logs WHERE user_id="+id+" AND action='UPDATE_AVATAR'")),auditBefore+1);assert.equal(sql('SELECT version FROM user_avatars WHERE user_id='+id),String(after.version));
 // Chặn ghi audit sau khi service đã sửa ảnh; lỗi phải rollback cả ảnh và counter, không có trạng thái nửa chừng.
 try{
  sql(guard+`CREATE FUNCTION qa_avatar_audit_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.user_id=${id} AND NEW.action='UPDATE_AVATAR' THEN RAISE EXCEPTION 'QA avatar rollback probe'; END IF; RETURN NEW; END $$; CREATE TRIGGER qa_avatar_audit_failure BEFORE INSERT ON audit_logs FOR EACH ROW EXECUTE FUNCTION qa_avatar_audit_failure();`);
  const winning=results[0].status===200?0:1;const rejected=await api('account/avatar','PUT',{imageBase64:images[1-winning],expectedVersion:after.version});assert.equal(rejected.status,503);
  const rolledBack=await (await api('users/'+id+'/avatar')).json();assert.deepEqual(rolledBack,after);assert.equal(Number(sql("SELECT count(*) FROM audit_logs WHERE user_id="+id+" AND action='UPDATE_AVATAR'")),auditBefore+1);assert.equal(sql('SELECT auth_version FROM users WHERE user_id='+id),authBefore);
 }finally{sql(guard+'DROP TRIGGER IF EXISTS qa_avatar_audit_failure ON audit_logs; DROP FUNCTION IF EXISTS qa_avatar_audit_failure();');const current=await (await api('users/'+id+'/avatar')).json();assert.equal((await api('account/avatar?expectedVersion='+current.version,'DELETE')).status,204);}
 assert.equal((await (await api('users/'+id+'/avatar')).json()).avatarBase64,null);console.log('PASS real PostgreSQL concurrent PUT: one200/one409, one audit; audit failure rolls back image/version; auth_version unchanged; QA image cleared');
})().catch(e=>{console.error(e.message);process.exitCode=1;});
