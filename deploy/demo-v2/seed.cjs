const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process'),assert=require('node:assert/strict');
const scenario=require('./scenario.cjs');
const output=process.env.DEMO_OUTPUT,privateDir=process.env.DEMO_PRIVATE_DIR;
assert.ok(output&&privateDir,'Explicit output/private paths required');fs.mkdirSync(output,{recursive:true});
const credential=JSON.parse(fs.readFileSync(path.join(privateDir,'accounts.local.json'),'utf8'));
const psql=process.env.DEMO_PSQL||'C:/Program Files/PostgreSQL/18/bin/psql.exe';
const quote=s=>"'"+String(s).replaceAll("'","''")+"'";
// Kiểm toàn bộ tham chiếu trước request đầu: phát hiện người ngoài project hoặc cha chưa tồn tại mà không tạo data dở.
for(const [project,rows]of Object.entries(scenario.issues)){
 const known=new Set();for(const [key,type,parent,summary,description,note,points,assignee]of rows){
  assert.ok(!known.has(key),'Duplicate scenario key');assert.ok(!parent||known.has(parent),'Unknown parent');
  assert.ok(!assignee||scenario.membership[project][assignee],'Assignee is outside project');
  assert.ok(description.length<=255&&summary.length<=255&&note.length>20);known.add(key);
 }
}
// Mọi ghi SQL chỉ vào cluster staging loopback55433; không cho trỏ seed trực tiếp lên VPS.
function sql(statement){return cp.execFileSync(psql,['-X','-w','-h','127.0.0.1','-p','55433','-U','regression','-d','scrum_demo_v2','-At','-v','ON_ERROR_STOP=1','-f','-'],{input:statement,encoding:'utf8',windowsHide:true,stdio:['pipe','pipe','pipe']}).trim();}
assert.equal(sql("select current_database()||'/'||inet_server_port();"),'scrum_demo_v2/55433');
const clock=(day,hour=10,minute=0)=>new Date(Date.UTC(2026,11,7+day,hour,minute)).toISOString().slice(0,19);
const state={version:scenario.version,anchor:'2026-12-07',accounts:{},projects:{},issues:{},events:[]};
const people={},retime=[],eventTables={audit_logs:['audit_id','created_at'],notifications:['notification_id','created_at'],issue_transitions:['transition_id','transitioned_at'],sprint_metric_points:['point_id','recorded_at'],issue_comments:['comment_id','created_at'],issue_attachments:['attachment_id','uploaded_at']};
const save=()=>fs.writeFileSync(path.join(output,'manifest.json'),JSON.stringify(state,null,2));
// Chụp mốc ID quanh từng API tuần tự để gắn đúng audit, notification, metric vào cùng một sự kiện mô phỏng.
function marks(){return JSON.parse(sql('select json_build_object('+Object.entries(eventTables).map(([t,[id]])=>`${quote(t)},(select coalesce(max(${id}),0) from ${t})`).join(',')+');'));}
async function request(actor,route,method='GET',body,headers={}){
 const r=await fetch('http://127.0.0.1:8084/api/'+route,{method,headers:{...(people[actor]?.token?{Authorization:'Bearer '+people[actor].token}:{}),...(body?{'Content-Type':'application/json'}:{}),...headers},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(30000)});
 if(!r.ok)throw Error(method+' '+route+' HTTP '+r.status);const text=await r.text();return text?JSON.parse(text):null;
}
async function event(at,actor,route,method='GET',body,headers={}){
 // Khi thêm việc hoặc đóng sprint, chụp đúng cặp liên kết mới, kể cả việc chuyển sang sprint kế tiếp.
 const tracksLinks=/^sprints\/\d+\/(issues\/\d+|complete)/.test(route);
 const links=()=>JSON.parse(sql("select coalesce(json_agg(sprint_id||'/'||issue_id),'[]'::json) from sprint_issues;"));
 const previousLinks=tracksLinks?new Set(links()):null;
 const before=marks(),result=await request(actor,route,method,body,headers),after=marks();
 for(const [table,[id,time]]of Object.entries(eventTables))if(after[table]>before[table])retime.push(`UPDATE ${table} SET ${time}=${quote(at)}${table==='issue_comments'?`,updated_at=${quote(at)}`:''} WHERE ${id}>${before[table]} AND ${id}<=${after[table]};`);
 if(tracksLinks)for(const pair of links())if(!previousLinks.has(pair)){const [sprint,issue]=pair.split('/').map(Number);retime.push(`UPDATE sprint_issues SET added_at=${quote(at)} WHERE sprint_id=${sprint} AND issue_id=${issue};`);}
 if(method==='POST'&&route==='issues')retime.push(`UPDATE issues SET created_at=${quote(at)},updated_at=${quote(at)} WHERE issue_id=${result.issueId};`);
 if(method==='PUT'&&/^issues\/\d+/.test(route)){const id=Number(route.split('/')[1].split('?')[0]);retime.push(`UPDATE issues SET updated_at=${quote(at)} WHERE issue_id=${id};`);}
 if(method==='POST'&&route==='boards')retime.push(`UPDATE boards SET created_at=${quote(at)} WHERE board_id=${result.boardId};`);
 if(method==='POST'&&route==='sprints')retime.push(`UPDATE sprints SET created_at=${quote(at)} WHERE sprint_id=${result.sprintId};`);
 if(method==='POST'&&route==='projects/create')retime.push(`UPDATE projects SET created_at=${quote(at)} WHERE project_id=${result.projectId};`);
 state.events.push({at,actor,route,method,changed:Object.fromEntries(Object.keys(before).map(k=>[k,after[k]-before[k]]))});return result;
}
// Actor alias của kịch bản tách khỏi username hiển thị; ID lấy từ auth/me, không giả định vị trí trong users.
async function login(){for(const a of credential.accounts){const pair=await request(null,'auth/login','POST',{email:a.email,password:a.password});people[a.alias]={...a,token:pair.token};const me=await request(a.alias,'auth/me');people[a.alias].id=me.user.id;state.accounts[a.alias]={id:me.user.id,name:a.name,email:a.email,username:a.username};}}
async function bootstrap(){
 assert.equal(sql('select count(*) from projects;'),'0','Seed starts only in empty staging');
 await login();state.roles=await request('admin','user-role');
 // Task do backend khởi tạo sẵn; lấy ID thật thay vì POST tạo lại loại hệ thống bị bảo vệ.
 const catalog=await request('admin','issue-types');
 state.types={};for(const name of ['Epic','Story','Task','Bug']){
  state.types[name]=name==='Task'?catalog.find(t=>t.typeName.trim().toLowerCase()==='task'):await event(clock(-64),'admin','issue-types','POST',{typeName:name});
  assert.ok(state.types[name],'Missing system Task');
 }
 state.statuses={};for(const [key,name,category]of [['todo','Cần làm','TO_DO'],['doing','Đang thực hiện','IN_PROGRESS'],['review','Chờ kiểm thử','IN_PROGRESS'],['done','Hoàn thành','DONE']])state.statuses[key]=await event(clock(-64),'admin','issue-statuses','POST',{statusName:name,statusCategory:category});
 for(const [from,to]of [['todo','doing'],['doing','review'],['review','doing'],['review','done'],['doing','done'],['done','doing']])await event(clock(-64),'admin','workflows/rules','POST',{fromStatusId:state.statuses[from].statusId,toStatusId:state.statuses[to].statusId});
 for(const p of scenario.projects){
  const project=await event(clock(-63,9),p.owner,'projects/create','POST',{projectName:p.name,projectKey:p.key,description:p.description});state.projects[p.key]={...p,...project,sprints:[]};const id=project.projectId;
  for(const [alias,roleName]of Object.entries(scenario.membership[p.key])){
   const role=state.roles.find(r=>r.roleName===roleName);assert.ok(role);
   sql(`INSERT INTO project_members(project_id,user_id,role_id,assigned_at) VALUES(${id},${people[alias].id},${role.role},${quote(clock(-62,9))}) ON CONFLICT(project_id,user_id) DO UPDATE SET role_id=excluded.role_id,assigned_at=excluded.assigned_at;`);
  }
  // Mọi project dùng danh mục chung; không gán loại qua API legacy.
  const b=await event(clock(-60,16),p.owner,'boards','POST',{projectId:id,boardName:p.key==='SHOP'?'VietMart · Phát triển sản phẩm':'OpsHub · Nhóm vận hành',boardType:'SCRUM'});
  state.projects[p.key].boardId=b.boardId;const cols=[];
  for(const [n,key]of ['todo','doing','review','done'].entries()){
   const initial=b.columns.find(c=>c.columnName===({todo:'To Do',doing:'In Progress',done:'Done'})[key]);let colId;
   if(initial){colId=initial.columnId;await event(clock(-60,16),p.owner,'boards/columns/'+colId,'PATCH',{columnName:state.statuses[key].statusName});}
   else {const changed=await event(clock(-60,16),p.owner,'boards/columns','POST',{boardId:b.boardId,columnName:state.statuses[key].statusName,position:n});colId=changed.columns.find(c=>c.columnName===state.statuses[key].statusName).columnId;}
   await event(clock(-60,16),p.owner,'boards/columns/map-status','POST',{columnId:colId,statusId:state.statuses[key].statusId});cols.push({columnId:colId,position:n});
   if(key==='review')await event(clock(-60,16),p.owner,'boards/columns/'+colId,'PATCH',{wipLimit:2});
  }
  const latest=await request(p.owner,'boards/'+b.boardId);await event(clock(-60,16),p.owner,`boards/${b.boardId}/columns/order`,'PUT',cols,{'X-Expected-Column-Order':latest.columnOrderToken});
  for(let i=0;i<p.closed+2;i++){
   const start=(p.key==='SHOP'?-49:-21)+14*i;
   const labels=p.key==='SHOP'?['Tài khoản và địa chỉ','Khám phá sản phẩm','Giỏ hàng và ưu đãi','Thanh toán và đơn hàng','Hoàn thiện vận hành']:['Tài sản và bàn giao','Tiếp nhận hỗ trợ','Thu hồi và SLA'];
   const goals=p.key==='SHOP'?['Khách đăng ký, đăng nhập và lưu địa chỉ tin cậy.','Khách tìm và chọn đúng biến thể sản phẩm còn hàng.','Giỏ hàng tính đúng tiền, mã ưu đãi và phí giao hàng.','Chốt đơn an toàn, hiển thị tiến độ và tiếp nhận trả hàng.','Hỗ trợ chăm sóc khách hàng và chuẩn hóa tệp cho đội kho.']:['Hành chính tra được tài sản và bàn giao có chứng từ.','Nhân viên gửi được yêu cầu; IT nhận việc và phản hồi rõ ràng.','Giữ lịch sử thu hồi và thống nhất cách tính hạn phản hồi.'];
   const sprint=await event(clock(-60,15),p.owner,'sprints','POST',{projectId:id,sprintName:`Sprint ${i+1} · ${labels[i]}`,startDate:clock(start,9),endDate:clock(start+14,17),goal:goals[i]});state.projects[p.key].sprints.push({...sprint,startDay:start});
  }
 }
 save();console.log('PASS identity, catalogs, memberships, boards and eight future sprint plans');
}
async function createIssues(){for(const p of scenario.projects){let n=0;for(const row of scenario.issues[p.key]){
 const [key,type,parent,summary,description,note,points,assignee,phase]=row;assert.ok(description.length<=255);
 const project=state.projects[p.key],ref=p.key+'.'+key,createdDay=type==='Epic'?-60:phase<0?-3:Math.min(project.sprints[phase].startDay-3,-2),hour=9+(n++%6);
 // Cha phải tồn tại trước con. Giờ của con tối thiểu sau cha 30 phút, dù bug được phát hiện ở phase khác.
 const plus=(at,minutes)=>new Date(Date.parse(at+'Z')+minutes*60000).toISOString().slice(0,19);
 const parentAt=parent?plus(state.issues[p.key+'.'+parent].createdAt,30):null;
 const at=parentAt&&parentAt>clock(createdDay,hour)?parentAt:clock(createdDay,hour);
 const dto=await event(at,p.owner,'issues','POST',{projectId:project.projectId,issueTypeId:state.types[type].issueTypeId,summary,description,priority:type==='Bug'&&points>=3?'HIGH':type==='Epic'?'HIGH':points<=2?'LOW':'MEDIUM',...(parent?{parentIssueId:state.issues[p.key+'.'+parent].issueId}:{})});
 const item={...dto,ref,key,type,parent,description,note,points,assignee,phase,createdDay,createdAt:at,lastAt:at,final:'todo'};state.issues[ref]=item;
 await event(plus(at,5),p.owner,'issues/'+dto.issueId,'PUT',{storyPoints:points});item.lastAt=plus(at,5);
 if(assignee){assert.ok(scenario.membership[p.key][assignee]);await event(plus(at,10),p.owner,`issues/${dto.issueId}/assign?assigneeId=${people[assignee].id}`,'PUT');item.lastAt=plus(at,10);}
 }save();}console.log('PASS 76 individually authored issues, stable parent chains, estimates and assignees');}
// Mỗi chuyển trạng thái qua workflow thật; timestamp ở đây chỉ gắn vào dataset mô phỏng sau khi API commit.
async function transition(item,key,at){const project=state.projects[item.ref.split('.')[0]],actor=key==='review'||key==='done'?'tester':item.assignee||project.owner;
 await event(at,actor,`issues/${item.issueId}/status?statusId=${state.statuses[key].statusId}`,'PUT');item.final=key;item.lastAt=at;}
async function lifecycle(){for(const p of scenario.projects){const project=state.projects[p.key],all=Object.values(state.issues).filter(i=>i.projectId===project.projectId);
 for(let phase=0;phase<p.closed+2;phase++){
  const sprint=project.sprints[phase],start=sprint.startDay,initial=all.filter(i=>i.phase===phase),late=phase<=p.closed?initial.find(i=>i.type==='Bug'):null;
  for(const item of initial.filter(i=>i!==late))await event(clock(Math.min(start-1,-1),14),p.owner,`sprints/${sprint.sprintId}/issues/${item.issueId}`,'POST');
  if(phase>p.closed)continue;
  await event(clock(start,9),p.owner,`sprints/${sprint.sprintId}/start`,'PUT');retime.push(`UPDATE sprint_metrics SET started_at=${quote(clock(start,9))} WHERE sprint_id=${sprint.sprintId};`);
  if(late)await event(clock(start+1,11),p.owner,`sprints/${sprint.sprintId}/issues/${late.issueId}`,'POST');
  const links=await request(p.owner,`sprints/${sprint.sprintId}/issues`);const items=links.map(i=>Object.values(state.issues).find(x=>x.issueId===i.issueId));
  items.sort((a,b)=>({Task:0,Bug:1,Story:2}[a.type]-{Task:0,Bug:1,Story:2}[b.type])||a.issueId-b.issueId);
  const carry=p.key==='SHOP'?[new Set(['S4','T7','T8']),new Set(['S8','T12']),new Set(['S11','B6'])][phase]:new Set();
  const jobs=[];
  for(const [n,item]of items.entries()){
   if(phase<p.closed){const workDays=[2,3,4,7,8,9,10,11],day=start+workDays[Math.min(7,Math.floor(n*8/items.length))];
    if(item.final==='todo')await transition(item,'doing',clock(day,10,n*2));
    if(!carry?.has(item.key)){await transition(item,'done',clock(day,10,n*2+1));}
   }else{
    const desired=p.key==='SHOP'?({S11:'doing',B6:'doing',S12:'doing',T16:'doing',S13:'review',T17:'done',B8:'done'}[item.key]||'todo'):({S3:'doing',T5:'done',T6:'doing',B2:'doing'}[item.key]||'todo');
    if(desired!=='todo'){if(item.final==='todo')jobs.push({item,key:'doing',at:clock(start+2+Math.floor(n/4),10,n*2)});if(desired==='review')jobs.push({item,key:'review',at:clock(-1,14)});if(desired==='done')jobs.push({item,key:'done',at:clock(-2,15,n)});}
   }
  }
  for(const job of jobs.sort((a,b)=>a.at.localeCompare(b.at)))await transition(job.item,job.key,job.at);
  // Một điểm scope tăng và một lần điều chỉnh estimate làm burndown có biến động nghiệp vụ thật.
  if(phase===p.closed){const changing=items.find(i=>i.type==='Story'&&i.final==='todo');if(changing){await event(clock(-1,16),p.owner,'issues/'+changing.issueId,'PUT',{storyPoints:changing.points+2});changing.points+=2;changing.lastAt=clock(-1,16);}}
  if(phase<p.closed){const at=clock(start+11,17);await event(at,p.owner,`sprints/${sprint.sprintId}/complete?moveToSprintId=${project.sprints[phase+1].sprintId}`,'PUT');retime.push(`UPDATE sprint_metrics SET finished_at=${quote(at)} WHERE sprint_id=${sprint.sprintId};`);}
 }
 for(const epic of all.filter(i=>i.type==='Epic')){await transition(epic,'doing',clock(-1,16));const children=all.filter(i=>i.parent===epic.key&&i.type==='Story');if(children.every(i=>i.final==='done'))await transition(epic,'done',clock(-1,16,15));}
 save();}console.log('PASS real start/transition/carryover/complete history and report snapshots');}
async function comments(){for(const item of Object.values(state.issues).filter(i=>i.type!=='Epic')){
 const p=state.projects[item.ref.split('.')[0]],qa=p.key==='SHOP'?'mai':'tester',author=item.assignee||p.owner;
 const first=item.type==='Bug'?`Mình tái hiện được trên môi trường kiểm thử. ${item.description} Nhờ ${people[author].name} kiểm tra luồng này trước khi chốt bản phát hành.`:item.type==='Story'?`Chốt phạm vi của yêu cầu: ${item.description} Nhờ nhóm rà soát trường hợp biên; phần thay đổi ngoài phạm vi cần trao đổi trước khi làm.`:`Mình nhận phần việc này. ${item.note} Sẽ cập nhật bằng chứng kiểm tra trong luồng trao đổi này.`;
 const firstAt=[clock(item.createdDay,17),item.createdAt.slice(0,10)+'T17:00:00'].sort().at(-1);
 await event(firstAt,item.type==='Bug'?qa:p.owner,`issues/${item.issueId}/comments`,'POST',{commentText:first});
 const finalDay=item.final==='done'?item.lastAt.slice(0,10)+'T17:10:00':clock(-1,15),second=item.type==='Task'?`${item.note} ${item.final==='done'?'Đã kiểm tra và đối chiếu tiêu chí nghiệm thu, không còn lỗi chặn.':'Cần giữ bản nháp và thông báo lỗi rõ ở nhánh thất bại; mình sẽ cập nhật sau khi hoàn tất.'}`:`${item.note} ${item.final==='done'?'Bản sửa đã sẵn sàng để kiểm thử lại.':'Đang phân tích tác động; chưa xác nhận hoàn thành để tránh chuyển trạng thái sớm.'}`;
 await event(finalDay,author,`issues/${item.issueId}/comments`,'POST',{commentText:second});
 if(item.type==='Bug'){const text=item.final==='done'?`Đã retest ca tái hiện và trường hợp liên quan đến ${item.summary.toLowerCase()}. Kết quả đạt, không còn tái hiện trên bản đang kiểm tra.`:`Mình giữ bug mở vì chưa có đủ bằng chứng retest. ${item.note} Khi có bản sửa, nhờ báo để nhóm kiểm thử chạy lại ca gốc và kiểm tra hồi quy.`;
  const c=await event(finalDay,qa,`issues/${item.issueId}/comments`,'POST',{commentText:text});
  if(item.key==='B1'){await event(finalDay,qa,`issues/${item.issueId}/comments/${c.commentId}`,'PUT',{commentText:text+' Đã bổ sung kiểm tra dữ liệu sau tải lại trang.',expectedVersion:c.version});retime.push(`UPDATE issue_comments SET updated_at=${quote(finalDay)} WHERE comment_id=${c.commentId};`);}
 }
 }console.log('PASS 156 contextual discussions with reporter/developer/tester voices');save();}
async function attachments(){const manifest=JSON.parse(fs.readFileSync(path.join(output,'attachments.json'),'utf8'));for(const f of manifest){const item=state.issues[f.ref];assert.ok(item);const actor=f.actor||'tester';const before=marks(),form=new FormData(),bytes=fs.readFileSync(path.join(output,'attachments',f.name));form.append('file',new Blob([bytes],{type:f.mime}),f.name);
 const r=await fetch(`http://127.0.0.1:8084/api/issues/${item.issueId}/attachments`,{method:'POST',headers:{Authorization:'Bearer '+people[actor].token},body:form});if(!r.ok)throw Error('Attachment upload '+r.status);const data=await r.json(),after=marks();const at=item.final==='done'?item.lastAt.slice(0,10)+'T16:50:00':clock(-1,11);
 for(const [table,[id,time]]of Object.entries(eventTables))if(after[table]>before[table])retime.push(`UPDATE ${table} SET ${time}=${quote(at)} WHERE ${id}>${before[table]} AND ${id}<=${after[table]};`);
 const download=await fetch(`http://127.0.0.1:8084/api/issues/${item.issueId}/attachments/${data.attachmentId}/content`,{headers:{Authorization:'Bearer '+people[actor].token}});assert.ok(download.ok);assert.deepEqual(Buffer.from(await download.arrayBuffer()),bytes);f.attachmentId=data.attachmentId;
 }state.attachments=manifest;save();console.log('PASS sixteen nonempty readable files, byte-for-byte protected download');}
// Chỉ retime các bản ghi do lượt seed này tạo; toàn bộ lịch sử mô phỏng và state cuối commit cùng transaction.
function finalizeTimeline(){retime.push("UPDATE notifications SET read=(created_at<'2026-12-04'::timestamp OR notification_id%3=0);");
 fs.writeFileSync(path.join(output,'retime.sql'),"BEGIN;\nDO $$ BEGIN IF current_database()<>'scrum_demo_v2' OR inet_server_port()<>55433 THEN RAISE EXCEPTION 'Wrong staging'; END IF; END $$;\n"+retime.join('\n')+'\nCOMMIT;\n');sql(fs.readFileSync(path.join(output,'retime.sql'),'utf8'));state.complete=true;save();console.log('PASS coherent demo timeline committed; no mail, OTP or session tables copied');}
(async()=>{await bootstrap();await createIssues();await lifecycle();await comments();await attachments();finalizeTimeline();})().catch(e=>{save();console.error(e.message);process.exitCode=1;});
