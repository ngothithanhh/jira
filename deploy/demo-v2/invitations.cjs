const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process'),crypto=require('node:crypto');
const output=process.env.DEMO_OUTPUT,state=JSON.parse(fs.readFileSync(path.join(output,'manifest.json'),'utf8'));
if(!state.complete)throw Error('Finish business seed before invitation fixtures');
const quote=s=>"'"+String(s).replaceAll("'","''")+"'",id=a=>state.accounts[a].id,role=name=>state.roles.find(r=>r.roleName===name).role;
const entries=[
 {project:'SHOP',actor:'pm',recipient:'tester',role:'TESTER',state:'ACCEPTED',created:'2026-10-05 12:00:00+07',expires:'2026-10-12 12:00:00+07',decided:'2026-10-06 08:55:00+07'},
 {project:'SHOP',actor:'pm',recipient:'outsider',role:'DEVELOPER',state:'DECLINED',created:'2026-10-28 09:00:00+07',expires:'2026-11-04 09:00:00+07',decided:'2026-10-29 14:00:00+07'},
 {project:'SHOP',actor:'pm',recipient:'dung',role:'DEVELOPER',state:'REVOKED',created:'2026-11-17 09:00:00+07',expires:'2026-11-24 09:00:00+07',decided:'2026-11-18 10:00:00+07'},
 {project:'TEAM',actor:'outsider',recipient:'linh',role:'DEVELOPER',state:'EXPIRED',created:'2026-11-22 09:00:00+07',expires:'2026-11-29 09:00:00+07',decided:'2026-11-29 09:01:00+07'},
 {project:'SHOP',actor:'pm',recipient:'outsider',role:'DEVELOPER',state:'PENDING',created:'2026-12-06 09:00:00+07',expires:'2026-12-13 09:00:00+07',decided:null},
];
// Fixture lời mời trong ứng dụng, không tạo mail_outbox hoặc khai báo thư Gmail đã gửi.
let sql="BEGIN;\nDO $$ BEGIN IF current_database()<>'scrum_demo_v2' OR inet_server_port()<>55433 OR EXISTS(SELECT 1 FROM project_invitations) THEN RAISE EXCEPTION 'Wrong/nonempty invitation staging'; END IF; END $$;\n";
for(const e of entries){e.invitationId=crypto.randomUUID();const p=state.projects[e.project],email=state.accounts[e.recipient].email,hash=crypto.randomBytes(32).toString('hex');
 sql+=`INSERT INTO project_invitations(invitation_id,project_id,inviter_user_id,invited_user_id,email_normalized,role_id,state,token_hash,generation,expires_at,resend_after,accepted_user_id,decided_at,created_at,updated_at) VALUES (${quote(e.invitationId)},${p.projectId},${id(e.actor)},${id(e.recipient)},${quote(email)},${role(e.role)},${quote(e.state)},decode(${quote(hash)},'hex'),1,${quote(e.expires)},${quote(e.created)}::timestamptz+interval '60 seconds',${e.state==='ACCEPTED'?id(e.recipient):'NULL'},${e.decided?quote(e.decided):'NULL'},${quote(e.created)},${quote(e.decided||e.created)});\n`;
 // Người nhận thực hiện đồng ý/từ chối; người gửi chỉ tạo/thu hồi. Hết hạn là tác vụ hệ thống.
 const decisionActor=['ACCEPTED','DECLINED'].includes(e.state)?id(e.recipient):e.state==='EXPIRED'?'NULL':id(e.actor);
 sql+=`INSERT INTO audit_logs(user_id,action,entity_type,entity_id,project_id,description,created_at) VALUES (${decisionActor},${quote('INVITE_'+e.state)},'PROJECT',${p.projectId},${p.projectId},${quote('Lời mời '+email+' vào '+p.projectName+' - '+e.state)},${quote(e.decided||e.created)}::timestamptz AT TIME ZONE 'Asia/Ho_Chi_Minh');\n`;
 if(e.state==='PENDING')sql+=`INSERT INTO notifications(user_id,actor_id,invitation_id,notification_type,message,read,created_at) VALUES (${id(e.recipient)},${id(e.actor)},${quote(e.invitationId)},'PROJECT_INVITED',${quote('Nguyễn Minh Anh mời bạn tham gia VietMart để phối hợp triển khai quy trình bàn giao đơn cho đội vận hành.')},false,${quote(e.created)}::timestamptz AT TIME ZONE 'Asia/Ho_Chi_Minh');\n`;
}
sql+='TRUNCATE refresh_tokens;\nCOMMIT;\n';
cp.execFileSync(process.env.DEMO_PSQL||'C:/Program Files/PostgreSQL/18/bin/psql.exe',['-X','-w','-h','127.0.0.1','-p','55433','-U','regression','-d','scrum_demo_v2','-v','ON_ERROR_STOP=1','-f','-'],{input:sql,encoding:'utf8',windowsHide:true,stdio:'pipe'});
state.invitations=entries;fs.writeFileSync(path.join(output,'manifest.json'),JSON.stringify(state,null,2));
console.log('PASS five in-app invitation fixtures, pending notification and no SMTP queue; staging refresh sessions cleared');
