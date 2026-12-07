const fs=require('node:fs'),path=require('node:path');
const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
const root=process.env.DEMO_OUTPUT,files=JSON.parse(fs.readFileSync(path.join(root,'attachments.json'),'utf8'));
// Biến HTML wireframe do generate-files.py tạo thành PNG thật trước upload; không đổi đuôi HTML thành ảnh.
(async()=>{const browser=await chromium.launch({headless:true,executablePath:process.env.CHROMIUM_PATH});
try{const page=await browser.newPage({viewport:{width:960,height:820}});for(const f of files.filter(f=>f.mime==='image/png')){
 await page.setContent(fs.readFileSync(path.join(root,'attachments',f.name+'.html'),'utf8'));await page.screenshot({path:path.join(root,'attachments',f.name),fullPage:true});
}}finally{await browser.close();}console.log('PASS rendered four authored wireframes');})().catch(e=>{console.error(e.message);process.exitCode=1;});
