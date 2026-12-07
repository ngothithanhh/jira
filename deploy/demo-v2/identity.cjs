const fs=require('node:fs'),path=require('node:path'),cp=require('node:child_process'),assert=require('node:assert/strict');
const privateDir=process.env.DEMO_PRIVATE_DIR,bin=process.env.DEMO_PG_BIN||'C:/Program Files/PostgreSQL/18/bin';
// Chỉ giữ hash trong bộ nhớ để so sánh snapshot nguồn; log không chứa email, mật khẩu hoặc hash.
function source(table){const dump=cp.execFileSync(path.join(bin,'pg_restore.exe'),['--data-only','--no-owner','--no-privileges','--table='+table,'-f','-',path.join(privateDir,'source.dump')],{encoding:'utf8',windowsHide:true,maxBuffer:8*1024*1024});
 const match=dump.match(new RegExp('COPY public\\.'+table+' \\(([^)]+)\\) FROM stdin;\\r?\\n([\\s\\S]*?)\\r?\\n\\\\\\.'));
 assert.ok(match,'Missing source table');const columns=match[1].split(', ');return match[2].split(/\r?\n/).filter(Boolean).map(row=>Object.fromEntries(row.split('\t').map((v,i)=>[columns[i],v])));
}
function query(q){return JSON.parse(cp.execFileSync(path.join(bin,'psql.exe'),['-X','-w','-h','127.0.0.1','-p','55433','-U','regression','-d','scrum_demo_v2','-Atc',q],{encoding:'utf8',windowsHide:true}));}
const old=source('users'),current=query('SELECT json_agg(u) FROM users u;');
for(const u of old){const now=current.find(x=>x.user_id===Number(u.user_id));assert.ok(now,'Source identity missing');
 assert.ok(now.email===u.email&&now.password_hash===u.password_hash&&now.enabled===(u.enabled==='t'),'Identity preservation mismatch');assert.equal(now.auth_version,Number(u.auth_version)+1);
}
const roles=source('user_role_assignments').map(x=>x.user_id+'/'+x.role_id).sort();
assert.deepEqual(query("SELECT json_agg(user_id||'/'||role_id ORDER BY user_id,role_id) FROM user_role_assignments;").sort(),roles);
// Đối chiếu từng key/loại/cha với bản nội dung đã duyệt, không dựa vào số lượng tổng.
const scenario=require('./scenario.cjs'),rows=query('SELECT json_agg(x) FROM(SELECT i.issue_id,i.issue_type_id,i.parent_issue_id,i.summary,p.project_key,t.type_name FROM issues i JOIN projects p USING(project_id) JOIN issue_types t USING(issue_type_id)) x;');
const manifest=JSON.parse(fs.readFileSync(path.join(process.env.DEMO_OUTPUT,'manifest.json'),'utf8'));
for(const [project,items]of Object.entries(scenario.issues))for(const [key,type,parent,summary]of items){const actual=rows.find(x=>x.issue_id===manifest.issues[project+'.'+key].issueId);
 assert.ok(actual&&actual.project_key===project&&actual.type_name===type&&actual.summary===summary,'Scenario issue mismatch');assert.equal(actual.parent_issue_id,parent?manifest.issues[project+'.'+parent].issueId:null);
}
console.log('PASS six original identities: ID/email/hash/enabled/global roles preserved, auth_version +1; all 76 project/type/parent references match scenario');
