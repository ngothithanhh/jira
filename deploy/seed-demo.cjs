const fs=require('node:fs'),assert=require('node:assert/strict');
const dir='/seed',credentials=JSON.parse(fs.readFileSync(dir+'/credentials.local.json','utf8'));
const file=dir+'/seed-state.json',state=fs.existsSync(file)?JSON.parse(fs.readFileSync(file,'utf8')):{version:1};
const save=()=>fs.writeFileSync(file,JSON.stringify(state,null,2),{mode:0o600});
const people={};
// Gọi API private bằng token của đúng tài khoản mẫu; lỗi thì dừng, không tự gửi lại mutation.
async function api(who,route,method='GET',body,headers={}){
 const r=await fetch('http://backend:8080/api/'+route,{method,headers:{...(people[who]?.token?{Authorization:'Bearer '+people[who].token}:{}),...(body?{'Content-Type':'application/json'}:{}),...headers},body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(30000)});
 if(!r.ok)throw Error(method+' '+route+' failed HTTP '+r.status);
 const text=await r.text();return text?JSON.parse(text):null;
}
// Lưu kết quả sau response thành công để lần tiếp tục không tạo lại bản ghi đã xác nhận.
async function record(key,action){if(state[key]!==undefined)return state[key];const result=await action();state[key]=result;save();return result;}
// Đọc credential fixture ở thư mục private; token chỉ giữ trong bộ nhớ, không ghi checkpoint hoặc log.
async function login(){for(const u of credentials.users){const pair=await api(null,'auth/login','POST',{email:u.email,password:credentials.password});people[u.userName]={...u,token:pair.token};const me=await api(u.userName,'auth/me');people[u.userName].id=me.user.id;}}
// Checkpoint chỉ được dùng khi user, catalog, project và issue vẫn khớp DB đích; lệch thì dừng trước mutation.
async function validateCheckpoint(){
 if(state.userIds)for(const [key,id]of Object.entries(state.userIds))assert.equal(people[key]?.id,id,'Checkpoint user mismatch');
 const statuses=await api('admin','issue-statuses'),types=await api('admin','issue-types');
 for(const [key,value]of Object.entries(state)){
  if(/^status(todo|doing|review|done)$/.test(key))assert.ok(statuses.some(s=>s.statusId===value.statusId&&s.statusName===value.statusName),'Checkpoint status mismatch');
  if(/^type(Task|Bug|Epic)$/.test(key))assert.ok(types.some(t=>t.issueTypeId===value.issueTypeId&&t.typeName===value.typeName),'Checkpoint type mismatch');
  if(/^project(SHOP|TEAM)$/.test(key)){const current=await api('admin','projects/'+value.projectId);assert.equal(current.projectKey,value.projectKey,'Checkpoint project mismatch');assert.equal(current.projectName,value.projectName);}
  if(/^(SHOP|TEAM)issue\d+$/.test(key)){const current=await api('admin','issues/'+value.issueId);assert.equal(current.projectId,value.projectId,'Checkpoint issue mismatch');assert.equal(current.summary,value.summary);}
 }
}
// Chuẩn bị catalog và project qua API thật, sau đó xuất membership fixture cho đúng các ID vừa tạo.
async function prepare(){
 await login();
 await validateCheckpoint();
 state.userIds=Object.fromEntries(Object.entries(people).map(([key,p])=>[key,p.id]));save();
 let roles=await api('admin','user-role');let tester=roles.find(r=>r.roleName==='TESTER');
 if(!tester)tester=await record('testerRole',()=>api('admin','user-role','POST',{roleName:'TESTER'}));
 roles=await api('admin','user-role');state.roles=roles;save();
 const permissions=await api('admin','permissions');
 for(const name of ['VIEW_PROJECT','CREATE_ISSUE','EDIT_ISSUE']){
  const p=permissions.find(p=>p.permissionName===name);assert.ok(p);
  await record('testerGrant'+name,async()=>{await api('admin',`roles/${tester.role}/permissions?permissionId=${p.permissionId}`,'POST');return true;});
 }
 state.statuses={};
 for(const [key,statusName,statusCategory]of [['todo','Cần làm','TO_DO'],['doing','Đang thực hiện','IN_PROGRESS'],['review','Chờ kiểm thử','IN_PROGRESS'],['done','Hoàn thành','DONE']])state.statuses[key]=await record('status'+key,()=>api('admin','issue-statuses','POST',{statusName,statusCategory}));
 for(const [from,to]of [['todo','doing'],['doing','review'],['review','doing'],['review','done'],['doing','done'],['done','todo']])await record('rule'+from+to,()=>api('admin','workflows/rules','POST',{fromStatusId:state.statuses[from].statusId,toStatusId:state.statuses[to].statusId}));
 // Task được backend khởi tạo, không tạo lại hoặc giả định ID giữa các DB.
 const catalog=await api('admin','issue-types');
 state.types={};for(const name of ['Task','Bug','Epic']){
  state.types[name]=await record('type'+name,()=>name==='Task'?catalog.find(t=>t.typeName.trim().toLowerCase()==='task'):api('admin','issue-types','POST',{typeName:name}));
  assert.ok(state.types[name],'Missing system Task');
 }
 state.projects=[];
 for(const [key,name,owner,description]of [['SHOP','Cửa hàng trực tuyến','pm','Phát triển trải nghiệm mua sắm: giỏ hàng, thanh toán và theo dõi đơn.'],['TEAM','Cổng thông tin nội bộ','outsider','Dự án độc lập minh họa quyền truy cập theo thành viên.']]){
  const p=await record('project'+key,()=>api(owner,'projects/create','POST',{projectName:name,projectKey:key,description}));state.projects.push({...p,owner});save();
 }
 const developer=roles.find(r=>r.roleName==='DEVELOPER');assert.ok(developer);
 // Chỉ fixture thành viên mẫu của DB mới; không giả lập việc người dùng đã chấp nhận lời mời thật.
 const sql=`BEGIN;\nDO $$ BEGIN IF current_database()<>'scrum_prod' THEN RAISE EXCEPTION 'Wrong database'; END IF; END $$;\n`+
 state.projects.map(p=>[...['dev','tester'].map(k=>`INSERT INTO project_members(project_id,user_id,role_id,assigned_at) VALUES (${p.projectId},${people[k].id},${k==='dev'?developer.role:tester.role},localtimestamp) ON CONFLICT DO NOTHING;`)]).flat().join('\n')+'\nCOMMIT;\n';
 fs.writeFileSync(dir+'/seed-members.sql',sql,{mode:0o600});save();
 console.log('PASS prepared catalogs, project owners and clean member fixture; no email was sent');
}
// Chạy sau khi nạp membership của DB mới; tạo board/issue/sprint và sinh báo cáo qua vòng đời thật.
async function finish(){
 await login();await validateCheckpoint();assert.ok(state.projects?.length===2);
 for(const p of state.projects){
  const prefix=p.projectKey,owner=p.owner,id=p.projectId;
  // Mọi project dùng danh mục chung; không gán loại qua API legacy.
  const board=await record(prefix+'board',()=>api(owner,'boards','POST',{projectId:id,boardName:p.projectName+' · Scrum',boardType:'SCRUM'}));
  for(const [n,key]of ['todo','doing','review','done'].entries()){
   const result=await record(prefix+'column'+key,async()=>{
    const initial=board.columns.find(c=>c.columnName===({todo:'To Do',doing:'In Progress',done:'Done'})[key]);
    // Dùng lại ba cột backend đã tạo; chỉ thêm cột kiểm thử chưa có.
    if(initial){await api(owner,'boards/columns/'+initial.columnId,'PATCH',{columnName:state.statuses[key].statusName});return api(owner,'boards/'+board.boardId);}
    return api(owner,'boards/columns','POST',{boardId:board.boardId,columnName:state.statuses[key].statusName,position:n});
   });
   const col=result.columns.find(c=>c.columnName===state.statuses[key].statusName);assert.ok(col);
   await record(prefix+'map'+key,async()=>{await api(owner,'boards/columns/map-status','POST',{columnId:col.columnId,statusId:state.statuses[key].statusId});return true;});
  }
  // Lượt seed cũ có thể đã thêm bốn cột: chỉ dọn cột mặc định còn rỗng/chưa map, giữ các cột đã dùng.
  let snapshot=await api(owner,'boards/'+board.boardId);
  for(const initial of board.columns){const unused=snapshot.columns.find(c=>c.columnId===initial.columnId);if(unused&&!unused.mappedStatusIds.length)await api(owner,'boards/columns/'+unused.columnId,'DELETE');}
  snapshot=await api(owner,'boards/'+board.boardId);assert.equal(snapshot.columns.length,4,'Unexpected extra board columns');
  const ordered=['todo','doing','review','done'].map((key,position)=>({columnId:snapshot.columns.find(c=>c.mappedStatusIds.includes(state.statuses[key].statusId)).columnId,position}));
  await api(owner,`boards/${board.boardId}/columns/order`,'PUT',ordered,{'X-Expected-Column-Order':snapshot.columnOrderToken});
  const names=prefix==='SHOP'?['Xây dựng nền tảng mua sắm','Thiết kế trang danh sách sản phẩm','Tìm kiếm sản phẩm theo từ khóa','Thêm sản phẩm vào giỏ hàng','Cập nhật số lượng trong giỏ','Kiểm tra địa chỉ giao hàng','Tích hợp thanh toán đơn hàng','Khắc phục tổng tiền sau áp mã giảm giá','Thông báo trạng thái đơn hàng','Kiểm thử quy trình đặt hàng','Hướng dẫn sử dụng cho khách hàng','Tối ưu hiển thị trên điện thoại']:['Thiết kế cổng thông tin nhân sự','Quản lý thông báo nội bộ','Tìm kiếm tài liệu công ty','Kiểm thử phân quyền theo nhóm','Hoàn thiện hướng dẫn thành viên'];
  const issues=[];
  for(const [n,summary]of names.entries()){
   const issue=await record(prefix+'issue'+n,()=>api(owner,'issues','POST',{projectId:id,issueTypeId:state.types[n===0?'Epic':n===7?'Bug':'Task'].issueTypeId,summary,description:'Mục tiêu: '+summary+'. Hoàn tất khi chức năng hoạt động và đã được kiểm thử.',priority:n%4===0?'HIGH':'MEDIUM',...(n>0&&n<4?{parentIssueId:issues[0].issueId}:{})}));issues.push(issue);
   await record(prefix+'points'+n,()=>api(owner,'issues/'+issue.issueId,'PUT',{storyPoints:[0,3,5,8,2][n%5]}));
   if(n>0)await record(prefix+'assignee'+n,()=>api(owner,`issues/${issue.issueId}/assign?assigneeId=${people[n%3===0?'tester':'dev'].id}`,'PUT'));
  }
  const stamp=new Date(),day=n=>new Date(+stamp+n*86400000).toISOString().slice(0,19);
  const sprint=async(label,start,end,goal)=>record(prefix+'sprint'+label,()=>api(owner,'sprints','POST',{projectId:id,sprintName:label,startDate:day(start),endDate:day(end),goal}));
  const closed=await sprint('Sprint 1 · Khởi động',-14,0,'Hoàn thành nền tảng và trải nghiệm ban đầu');
  for(const i of issues.slice(1,3))await record(prefix+'closedlink'+i.issueId,async()=>{await api(owner,`sprints/${closed.sprintId}/issues/${i.issueId}`,'POST');return true;});
  await record(prefix+'closedstart',async()=>{await api(owner,`sprints/${closed.sprintId}/start`,'PUT');return true;});
  for(const i of issues.slice(1,3))for(const key of ['doing','done'])await record(prefix+'closed'+i.issueId+key,()=>api(owner,`issues/${i.issueId}/status?statusId=${state.statuses[key].statusId}`,'PUT'));
  await record(prefix+'closedcomplete',async()=>{await api(owner,`sprints/${closed.sprintId}/complete`,'PUT');return true;});
  const active=await sprint('Sprint 2 · Chức năng cốt lõi',0,14,'Hoàn thiện chức năng ưu tiên và kiểm thử nhóm');
  for(const i of issues.slice(3,8))await record(prefix+'activelink'+i.issueId,async()=>{await api(owner,`sprints/${active.sprintId}/issues/${i.issueId}`,'POST');return true;});
  await record(prefix+'activestart',async()=>{await api(owner,`sprints/${active.sprintId}/start`,'PUT');return true;});
  for(const [n,i]of issues.slice(3,6).entries()){
   await record(prefix+'move'+i.issueId,()=>api(owner,`issues/${i.issueId}/status?statusId=${state.statuses.doing.statusId}`,'PUT'));
   if(n===1)await record(prefix+'review'+i.issueId,()=>api(owner,`issues/${i.issueId}/status?statusId=${state.statuses.review.statusId}`,'PUT'));
  }
  await sprint('Sprint 3 · Hoàn thiện',14,28,'Tối ưu trải nghiệm và xử lý phản hồi');
  await record(prefix+'comment',()=>api('dev',`issues/${issues[3].issueId}/comments`,'POST',{commentText:'Đã thống nhất tiêu chí nghiệm thu. Nhờ nhóm kiểm thử rà soát thêm các trường hợp biên.'}));
  p.boardId=board.boardId;p.activeSprintId=active.sprintId;p.issueIds=issues.map(i=>i.issueId);save();
 }
 state.complete=true;save();console.log('PASS clean demo seeded: 2 projects, 2 boards, 6 sprints, 17 issues, comments, audit, notifications and real report snapshots');
}
(process.argv[2]==='prepare'?prepare:finish)().catch(e=>{console.error(e.message);process.exitCode=1;});
