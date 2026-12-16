const {test,before,after}=require('node:test'),assert=require('node:assert/strict'),http=require('node:http'),fs=require('node:fs'),path=require('node:path');
const {chromium,webkit}=require('playwright'),{compareNote}=require('../editor/compare.cjs');
let server,url;
function readSharedEditorAsset(name){
 const generated=path.join(__dirname,'../../sdk-packaging/sdk/build/generated/assets/cnote/editor',name);
 if(fs.existsSync(generated))return fs.readFileSync(generated);
 const sourceRoot=path.join(__dirname,'../../.shared-source');
 if(name==='themes.js'){
  const ws=fs.readFileSync(path.join(sourceRoot,'editor/workspace.js'),'utf8');
  const themes=fs.readFileSync(path.join(sourceRoot,'editor/themes.json'),'utf8');
  return Buffer.from(ws.split('// Capture before tool editors')[0].replace('/* THEME_CATALOG */ []',themes),'utf8');
 }
 const map={
  'editor.js':'editor/editor.js','style.css':'editor/style.css','icons.css':'editor/icons.css',
  'table-text.js':'tools/table-text.js','bootstrap-icons.ttf':'assets/bootstrap-icons.ttf'
 };
 if(map[name]&&fs.existsSync(path.join(sourceRoot,map[name])))return fs.readFileSync(path.join(sourceRoot,map[name]));
 return null;
}
before(async()=>{server=http.createServer((req,res)=>{const pathname=new URL(req.url,'http://localhost').pathname;const name=path.basename(pathname)||'index.html';let content=null;if(pathname.startsWith('/assets/cnote/editor/')){content=readSharedEditorAsset(name);}else{const file=path.join(__dirname,'../../app/src/main/assets/editor',name);if(fs.existsSync(file))content=fs.readFileSync(file);}if(!content){res.writeHead(404).end();return;}res.setHeader('Content-Type',({'.html':'text/html; charset=utf-8','.js':'text/javascript; charset=utf-8','.css':'text/css; charset=utf-8','.ttf':'font/ttf'})[path.extname(name)]||'text/plain');res.end(content);});await new Promise(r=>server.listen(0,'127.0.0.1',r));url=`http://127.0.0.1:${server.address().port}/assets/editor/index.html`;});
after(()=>new Promise(r=>server.close(r)));
test('English editor localizes controls and status without changing note content',async()=>{
 const browser=await chromium.launch({headless:true});
 try {
  const page=await browser.newPage();
  await page.addInitScript(()=>{window.Android={editorLanguage:()=> 'en',postMessage:()=>{}};});
  await page.goto(url);
  assert.equal(await page.locator('html').getAttribute('lang'),'en');
  assert(await page.getByRole('heading',{name:'Jot it down'}).isVisible());
  assert.equal(await page.getByRole('button',{name:'Bold',exact:true}).count(),1);
  assert.equal(await page.getByRole('button',{name:'Highlight',exact:true}).count(),1);
  assert.equal(await page.getByRole('button',{name:'Callout',exact:true}).count(),1);
  assert.equal(await page.getByRole('button',{name:'Find in note',exact:true}).count(),1);
  await page.evaluate(()=>{
   cnote.receive({type:'load',id:'localized',title:'保存',html:'<p>保存</p>'});
   cnote.receive({type:'state',status:'离线模式 · 笔记保存在本机'});
  });
  assert.equal(await page.getByRole('textbox',{name:'Note content'}).textContent(),'保存');
  assert.equal(await page.locator('#status').textContent(),'Offline · Notes stay on this device');
  await page.evaluate(()=>cnote.action('delete'));
  assert.match(await page.locator('#dialog-body').textContent(),/“保存” will be removed/);
 }finally{await browser.close();}
});
test('HTML diff keeps exact versions including formatting and empty sides',()=>{for(const [left,right]of [['<p><b>旧</b></p><p>相同</p>','<p><i>新</i></p><p>相同</p>'],['','<p>new</p>'],['<table><tr><td>A</td></tr></table>','<table><tr><td>B</td></tr></table>']]){const parts=compareNote({left,right});assert.equal(parts.filter(p=>p.kind!=='added').map(p=>p.html).join(''),left);assert.equal(parts.filter(p=>p.kind!=='removed').map(p=>p.html).join(''),right);}});
for(const [name,type]of [['Chromium',chromium],['WebKit',webkit]])test(name+' mobile conflicts and images',async t=>{
 const browser=await type.launch({headless:true});try{
 const context=await browser.newContext({viewport:{width:390,height:844},hasTouch:true}),page=await context.newPage(),errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.addInitScript(()=>{window.messages=[];window.Android={postMessage:raw=>{const m=JSON.parse(raw);messages.push(m);if(m.type==='change')setTimeout(()=>cnote.receive({type:'saved',id:m.id,seq:m.seq}),0);if(m.type==='resolve')setTimeout(()=>cnote.receive({type:'dialog',kind:'conflict_result',data:{id:m.id,ok:true,html:m.html||'',pending_sync:m.choice!=='cloud'}}),0);}};});
 await page.goto(url);await page.waitForFunction(()=>!!window.cnote);assert.equal(await page.locator('#image-actions').isVisible(),false);
 const receive=e=>page.evaluate(e=>cnote.receive(e),e);
 await t.test('each diff is explicitly selected, previews rich content, and reports the saved result',async()=>{
  const local='<h1>共同</h1><p><b>本地</b></p><p>中间</p><p>本地尾部</p>',cloud='<h1>共同</h1><p><i>云端</i></p><p>中间</p><p>云端尾部</p>';
  await receive({type:'load',id:'conflict',title:'冲突',html:local});await receive({type:'dialog',kind:'conflict_view',data:{id:'conflict',title:'冲突',local,cloud,revision:3,etag:'v2'}});
  await page.waitForFunction(()=>document.querySelectorAll('.conflict-change').length===2);assert(await page.getByRole('button',{name:'保存合并结果',exact:true}).isDisabled());
  assert(await page.locator('.conflict-hint').isVisible());assert.equal(await page.locator('.conflict-hint').textContent(),'点击差异旁的标记，选择保留本地或云端内容');
  assert.deepEqual(await page.locator('.conflict-change').first().locator('.conflict-version-label').allTextContents(),['本地','云端']);
  const portrait=await page.locator('.conflict-change').first().evaluate(section=>{
   const bounds=selector=>section.querySelector(selector).getBoundingClientRect();
   const local=bounds('.conflict-version.mine'),result=bounds('.conflict-version.result'),cloud=bounds('.conflict-version.cloud'),arrow=bounds('.conflict-arrow.mine');
   return {unified:local.bottom<=cloud.top&&local.left===cloud.left,resultHidden:result.height===0,touchHeight:arrow.height,fits:section.getBoundingClientRect().right<=innerWidth};
  });assert(portrait.unified);assert(portrait.resultHidden);assert(portrait.touchHeight>=44);assert(portrait.fits);
  await page.locator('.conflict-change').first().getByRole('button',{name:'选择云端',exact:true}).tap();await page.locator('.conflict-change').nth(1).getByRole('button',{name:'选择本地',exact:true}).tap();
  const expected='<h1>共同</h1><p><i>云端</i></p><p>中间</p><p>本地尾部</p>';assert.equal(await page.locator('.conflict-preview').innerHTML(),expected);
  for(const width of [360,844,1024,390]){
   await page.setViewportSize({width,height:width>700?500:844});
   const layout=await page.locator('.conflict-change').first().evaluate(section=>{
    const local=section.querySelector('.conflict-version.mine').getBoundingClientRect(),result=section.querySelector('.conflict-version.result').getBoundingClientRect(),cloud=section.querySelector('.conflict-version.cloud').getBoundingClientRect();
    return {unified:local.bottom<=cloud.top&&local.left===cloud.left&&result.height===0,columns:local.right<=result.left&&result.right<=cloud.left,pageFits:document.documentElement.scrollWidth<=innerWidth};
   });assert(width<=700?layout.unified:layout.columns);assert(layout.pageFits);
   assert.equal(await page.locator('.conflict-preview').innerHTML(),expected);
   assert.equal(await page.locator('.conflict-change').first().getByRole('button',{name:'选择云端',exact:true}).getAttribute('aria-pressed'),'true');
  }
  await page.getByRole('button',{name:'保存合并结果',exact:true}).tap();await page.waitForFunction(()=>document.getElementById('dialog-title').textContent==='已应用你的选择');
  const m=await page.evaluate(()=>messages.filter(m=>m.type==='resolve').at(-1));assert.equal(m.html,expected);assert.equal(m.revision,3);assert.equal(m.etag,'v2');assert((await page.locator('#dialog-body').textContent()).includes('差异 1：使用云端；差异 2：保留本地'));
  await page.getByRole('button',{name:'完成',exact:true}).tap();
 });
 await t.test('re-review after a stale rejection diffs the current local content, not the cached copy',async()=>{
  const local='<p>甲</p><p>共同</p>',cloud='<p>乙</p><p>共同</p>';
  await receive({type:'load',id:'stale',title:'过期',html:local});
  await receive({type:'dialog',kind:'conflict_view',data:{id:'stale',title:'过期',local,cloud,revision:5,etag:'v5'}});
  await page.waitForFunction(()=>document.querySelectorAll('.conflict-change').length===1);
  await page.locator('.conflict-arrow.cloud').tap();assert.equal(await page.locator('.conflict-preview').innerHTML(),cloud);
  await page.evaluate(()=>{
   document.getElementById('dialog-actions').lastElementChild.click();
   cnote.receive({type:'dialog',kind:'conflict_result',data:{id:'stale',ok:false,message:'本地笔记已更新，请重新打开冲突对比'}});
  });
  assert((await page.locator('#dialog-body').textContent()).includes('本地笔记已更新'));
  await page.locator('#dialog-actions').getByRole('button',{name:'稍后处理',exact:true}).tap();
  await page.waitForFunction(()=>!document.getElementById('dialog').open);
  await receive({type:'dialog',kind:'conflict_view',data:{id:'stale',title:'过期',local:cloud,cloud,revision:6,etag:'v6'}});
  await page.waitForFunction(()=>document.getElementById('dialog').open&&document.getElementById('dialog-body').textContent.includes('内容一致'));
  assert.equal(await page.locator('.conflict-change').count(),0);
  await page.getByRole('button',{name:'稍后处理',exact:true}).tap();
 });
 await t.test('unified rows highlight changed text and can be selected directly without changing HTML',async()=>{
  const local='<p>height: 400</p><p>共同内容</p>',cloud='<p>height: 500</p><p>共同内容</p>';
  await receive({type:'dialog',kind:'conflict_view',data:{id:'inline',title:'行内差异',local,cloud,revision:4,etag:'v3'}});
  await page.waitForSelector('.conflict-change');
  assert.equal(await page.locator('.conflict-version.mine mark').textContent(),'4');
  assert.equal(await page.locator('.conflict-version.cloud mark').textContent(),'5');
  await page.locator('.conflict-change .conflict-version.cloud .conflict-code-text').tap();
  assert.equal(await page.locator('.conflict-arrow.cloud .conflict-inline-symbol').textContent(),'✓');
  assert.equal(await page.locator('.conflict-arrow.mine').getAttribute('aria-pressed'),'false');
  assert.equal(await page.locator('.conflict-preview').innerHTML(),cloud);
  await page.getByRole('button',{name:'查看内容差异',exact:true}).tap();
  assert.equal(await page.locator('.conflict-preview').innerHTML(),cloud);
  await page.locator('.conflict-arrow.mine').tap();
  assert.equal(await page.locator('.conflict-preview').innerHTML(),local);
  await page.getByRole('button',{name:'保存合并结果',exact:true}).tap();
  await page.waitForFunction(()=>document.getElementById('dialog-title').textContent==='已应用你的选择');
  const saved=await page.evaluate(()=>messages.filter(m=>m.type==='resolve').at(-1));assert.equal(saved.html,local);
  await page.getByRole('button',{name:'完成',exact:true}).tap();
 });
 await t.test('cancel preserves the conflict and cloud deletion has explicit choices',async()=>{
  const before=await page.evaluate(()=>messages.filter(m=>m.type==='resolve').length);
  await receive({type:'dialog',kind:'conflict_view',data:{id:'missing',title:'已删除',local:'<p>本地草稿</p>',cloud:'',revision:8,etag:'',missing:true}});
  await page.getByRole('button',{name:'稍后处理',exact:true}).tap();assert.equal(await page.evaluate(()=>messages.filter(m=>m.type==='resolve').length),before);
 });
 await t.test('touch selects images, zoom works, failed cut retains pixels and successful cut is undoable',async()=>{
  const src=await page.evaluate(()=>{const c=document.createElement('canvas');c.width=200;c.height=100;c.getContext('2d').fillRect(0,0,200,100);return c.toDataURL();});
  await receive({type:'load',id:'image',title:'图片',html:`<p>正文</p><p><img src="${src}" alt="测试图片"></p>`});await page.locator('#editor img').tap();await page.waitForSelector('#image-actions:visible');
  await page.locator('#image-actions').getByRole('button',{name:'放大查看',exact:true}).tap();assert(await page.locator('dialog.image-dialog').evaluate(el=>el.open));await page.getByRole('button',{name:'放大',exact:true}).tap();await page.getByRole('button',{name:'关闭',exact:true}).tap();
  await page.locator('#editor img').tap();await page.locator('#image-actions').getByRole('button',{name:'剪切图片',exact:true}).tap();let m=await page.evaluate(()=>messages.filter(m=>m.type==='image_clipboard').at(-1));assert.equal(m.src,src);assert.equal(await page.locator('#editor img').count(),1);
  await receive({type:'image_clipboard_result',token:m.token,ok:false,message:'clipboard unavailable'});assert.equal(await page.locator('#editor img').count(),1);
  await page.locator('#image-actions').getByRole('button',{name:'剪切图片',exact:true}).tap();m=await page.evaluate(()=>messages.filter(m=>m.type==='image_clipboard').at(-1));await receive({type:'image_clipboard_result',token:m.token,ok:true});assert.equal(await page.locator('#editor img').count(),0);
  await page.evaluate(()=>document.execCommand('undo'));assert.equal(await page.locator('#editor img').count(),1);await page.evaluate(()=>cnote.flush());await page.waitForTimeout(30);
  const html=await page.evaluate(()=>messages.filter(m=>m.type==='change'&&m.id==='image').at(-1).html);assert(html.includes(src));assert(!html.includes('image-actions'));
 });
 await t.test('saved body title is used by export and stale acknowledgements cannot replace it',async()=>{
  await receive({type:'load',id:'title',title:'文件名',html:'<h1>正文标题</h1>'});
  await page.locator('#editor').fill('修改标题');await page.evaluate(()=>cnote.flush());
  const change=await page.evaluate(()=>messages.filter(m=>m.type==='change'&&m.id==='title').at(-1));
  await receive({type:'saved',id:'title',seq:change.seq,title:'正文新标题'});
  await receive({type:'saved',id:'title',seq:change.seq-1,title:'过期标题'});
  await page.evaluate(()=>document.getElementById('export').click());await page.waitForFunction(()=>messages.some(m=>m.type==='export'&&m.id==='title'));
  assert.equal(await page.evaluate(()=>messages.filter(m=>m.type==='export'&&m.id==='title').at(-1).title),'正文新标题');
 });
 await t.test('shared highlight and callout tools work and survive sanitization',async()=>{
  await receive({type:'load',id:'highlight',title:'高亮',html:'<p>重点内容</p>'});
  await page.evaluate(()=>{
   const ed=document.getElementById('editor');
   const p=ed.querySelector('p');
   const r=document.createRange();
   r.setStart(p.firstChild,0);r.setEnd(p.firstChild,2);
   const s=getSelection();s.removeAllRanges();s.addRange(r);
  });
  await page.locator('#toolbar button[aria-label="高亮"]').tap();
  assert.equal(await page.locator('#editor mark').textContent(),'重点');
  const sanitized=await page.evaluate(()=>cnote.sanitize('<p><mark>保留高亮</mark></p><div class="note-callout"><p>提示</p></div>'));
  assert(sanitized.includes('<mark>保留高亮</mark>'));
  assert(sanitized.includes('note-callout'));
 });
 assert.deepEqual(errors,[]);
 }finally{await browser.close();}
});
