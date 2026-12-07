const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const Ajv=require(process.env.AJV_MODULE||'ajv');
const spec=JSON.parse(fs.readFileSync(path.join(__dirname,'specs/picker-lookups.openapi.json'),'utf8'));
// Response selected=null là hợp lệ khi chưa chọn hoặc ID ngoài scope; đối chiếu schema thật, không chỉ kiểm status200.
const schema={...spec.components.schemas.Page,components:spec.components};
const validate=new Ajv({nullable:true,strict:false,validateSchema:false}).compile(schema);
const page={items:[],page:0,size:20,totalItems:0,totalPages:0,selected:null};
assert.ok(validate(page),JSON.stringify(validate.errors));
assert.ok(validate({...page,selected:{id:4,label:'Sprint4',description:'Đang diễn ra',state:'ACTIVE'}}));
assert.equal(validate({...page,selected:{label:'Missing id'}}),false);
assert.equal(validate({...page,selected:{id:4,label:'Bad state',description:null,state:'DELETED'}}),false);
console.log('PASS OpenAPI page selected:null/object and rejects invalid selected shape/state');
