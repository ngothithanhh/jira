const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),crypto=require('node:crypto');
const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
const output=process.env.DEMO_OUTPUT,state=JSON.parse(fs.readFileSync(path.join(output,'manifest.json'),'utf8'));
const accounts=JSON.parse(fs.readFileSync(path.join(process.env.DEMO_PRIVATE_DIR,'accounts.local.json'),'utf8')).accounts;
const origin=process.env.DEMO_ORIGIN;assert.ok(['http://127.0.0.1:3134','https://scrum.vteach.site'].includes(origin));
const evidence=path.join(output,origin.startsWith('https:')?'browser-live':'browser-local');fs.mkdirSync(evidence,{recursive:true});
const passed=[],errors=[],check=s=>{passed.push(s);console.log('PASS '+s);};
// Kiểm qua BFF và UI thật, chỉ đọc nội dung demo; đăng nhập/đăng xuất là thay đổi phiên duy nhất.
async function api(page,route){return page.evaluate(async route=>{const r=await fetch('/api/backend/'+route),text=await r.text();return {status:r.status,data:text?JSON.parse(text):null};},route);}
const ok=r=>{assert.equal(r.status,200,'GET HTTP '+r.status);return r.data;};
async function login(page,alias){const user=accounts.find(a=>a.alias===alias);await page.goto(origin+'/app/sign-in');await page.getByLabel(/^Email/).fill(user.email);await page.getByLabel(/^Mật khẩu/).fill(user.password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await page.waitForURL('**/app/projects');await page.getByRole('heading',{name:'Dự án',exact:true}).waitFor();}
(async()=>{const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});
try{
 const context=await browser.newContext({viewport:{width:1600,height:1050}}),page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));
 await login(page,'admin');assert.equal(ok(await api(page,'projects/getList')).length,2);await page.screenshot({path:path.join(evidence,'projects.png'),fullPage:true});
 for(const p of Object.values(state.projects)){
  const list=ok(await api(page,`projects/${p.projectId}/issues/search?size=100`));assert.equal(list.totalItems,p.key==='SHOP'?52:24);
  const board=ok(await api(page,'boards/'+p.boardId));assert.equal(board.columns.length,4);assert.deepEqual(board.columns.map(c=>c.position),[0,1,2,3]);assert.ok(board.columns.every(c=>c.mappedStatusIds.length===1));
  for(const s of p.sprints.slice(0,p.closed+1)){
   const summary=ok(await api(page,`sprints/${s.sprintId}/reports/summary`));assert.ok(summary.baselineAvailable);assert.ok(summary.committedPoints>0);assert.equal(summary.current.invalidEstimateCount,0);
   const burn=ok(await api(page,`sprints/${s.sprintId}/reports/burndown`));assert.ok(burn.points.length>=3);assert.ok(burn.points.every((v,i,a)=>!i||v.recordedAt>=a[i-1].recordedAt));
   if(summary.state==='CLOSED')assert.ok(summary.completedPoints>0);else assert.ok(summary.current.remainingPoints>0);
  }
  const velocity=ok(await api(page,`projects/${p.projectId}/reports/velocity`));assert.equal(velocity.length,p.closed);assert.ok(velocity.every(v=>v.baselineAvailable&&v.completionAvailable&&v.completedPoints>0));
  await page.goto(origin+`/app/projects/${p.projectId}/board`);await page.locator('article[aria-label^="Card "]').first().waitFor();await page.screenshot({path:path.join(evidence,p.key+'-board.png'),fullPage:true});
  await page.goto(origin+`/app/projects/${p.projectId}/backlog`);await page.getByRole('heading',{name:/Backlog/}).first().waitFor();await page.screenshot({path:path.join(evidence,p.key+'-backlog.png'),fullPage:true});
 }
 check('two realistic projects, 76 issues, ordered boards/backlogs and all six real report baselines');
 const shop=state.projects.SHOP,active=shop.sprints[shop.closed];
 await page.goto(origin+`/app/projects/${shop.projectId}/reports?sprintId=${active.sprintId}`);await page.getByRole('heading',{name:'Báo cáo Scrum',exact:true}).waitFor();await page.getByRole('tab',{name:'Burndown',exact:true}).click();await page.getByRole('img',{name:/Biểu đồ bậc thang/}).waitFor();await page.screenshot({path:path.join(evidence,'burndown.png'),fullPage:true});
 await page.getByRole('tab',{name:'Velocity',exact:true}).click();await page.getByText('Snapshot sprint đã đóng',{exact:true}).waitFor();assert.equal(await page.locator('tbody tr').count(),3);await page.screenshot({path:path.join(evidence,'velocity.png'),fullPage:true});
 check('active burndown and three closed SHOP velocity bars render');
 // Đối chiếu từng tệp qua download bảo vệ bằng phiên; không chỉ kiểm metadata hay HTTP200.
 for(const file of state.attachments){const item=state.issues[file.ref],comments=ok(await api(page,`issues/${item.issueId}/comments`));if(item.type!=='Epic')assert.ok(comments.length>=2);
  const files=ok(await api(page,`issues/${item.issueId}/attachments`));assert.ok(files.some(a=>a.attachmentId===file.attachmentId));
  const response=await page.evaluate(async route=>{const r=await fetch(route);return {status:r.status,bytes:Array.from(new Uint8Array(await r.arrayBuffer()))};},`/api/backend/issues/${item.issueId}/attachments/${file.attachmentId}/content`);assert.equal(response.status,200);
  assert.equal(crypto.createHash('sha256').update(Buffer.from(response.bytes)).digest('hex'),crypto.createHash('sha256').update(fs.readFileSync(path.join(output,'attachments',file.name))).digest('hex'));
 }
 check('all sixteen protected PDF/CSV/PNG downloads match authored bytes and contextual discussions');
 const item=state.issues['SHOP.S12'];await page.goto(origin+`/app/projects/${shop.projectId}/issues`);await page.getByLabel('Tìm công việc',{exact:true}).fill(item.summary);await page.getByRole('button',{name:item.issueKey,exact:true}).click();await page.getByRole('list',{name:'Danh sách bình luận'}).waitFor();await page.screenshot({path:path.join(evidence,'issue-discussion.png'),fullPage:true});
 ok(await api(page,'admin/overview'));ok(await api(page,'admin/audit-logs'));ok(await api(page,`projects/${shop.projectId}/audit-logs`));ok(await api(page,'admin/role-permissions'));check('hierarchical issue details, discussion, overview and global/project audit are readable');
 await context.close();
 for(const alias of ['pm','outsider','dev','tester','sm','linh','huy','mai','dung']){
  const c=await browser.newContext(),p=await c.newPage();await login(p,alias);const projects=ok(await api(p,'projects/getList'));
  const expected=alias==='admin'?2:['dev','tester','mai'].includes(alias)?2:1;assert.equal(projects.length,expected);
  assert.equal((await api(p,'admin/overview')).status,403);
  if(alias==='outsider'||alias==='dung')assert.equal((await api(p,'projects/'+shop.projectId)).status,403);
  if(alias==='dev')assert.ok(ok(await api(p,'notifications/unread-count')).count>0);
  await c.close();
 }
 check('all ten logins work; ordinary users remain project-scoped, notifications available and system admin unique');
 assert.deepEqual(errors,[]);check('no uncaught browser errors');fs.writeFileSync(path.join(evidence,'results.json'),JSON.stringify({origin,passed,errors},null,2));
}finally{await browser.close();}})().catch(e=>{console.error(e.message);process.exitCode=1;});
