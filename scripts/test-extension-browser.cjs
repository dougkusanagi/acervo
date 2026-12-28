// Teste local com dados fictícios; não usa conta real nem instala dependências.
const { chromium } = require(process.env.ACERVO_PLAYWRIGHT_MODULE || 'playwright-core');
const { mkdtempSync, rmSync } = require('node:fs');
const { resolve, join } = require('node:path');
const { tmpdir } = require('node:os');
const http = require('node:http');
const assert = require('node:assert/strict');
const ROOT=resolve(__dirname, '..');
const artifacts=process.env.ACERVO_SCREENSHOTS || mkdtempSync(join(tmpdir(),'acervo-capturas-'));
const profile=mkdtempSync(join(tmpdir(),'acervo-e2e-'));
const graph='https://x.com/i/api/graphql/test-only/Bookmarks?variables=%7B%22count%22%3A20%7D';
const sent=[]; const requests=[]; const previas=[]; let tokenAtual='token-da-pagina';
function body(id,cursor){return {data:{bookmark_timeline_v2:{timeline:{instructions:[{type:'TimelineAddEntries',entries:[
 {content:{itemContent:{tweet_results:{result:{rest_id:id,core:{user_results:{result:{legacy:{screen_name:'teste',name:'Pessoa de teste'}}}},legacy:{full_text:'Post de teste',created_at:'Wed Nov 11 10:00:00 +0000 2026'}}}}}},
 {content:{cursorType:'Bottom',value:cursor}},
]}]}}}};}
const server=http.createServer((req,res)=>{let text='';req.on('data',s=>text+=s);req.on('end',()=>{
 res.setHeader('content-type','application/json');
 res.setHeader('Access-Control-Allow-Origin','*');res.setHeader('Access-Control-Allow-Headers','Authorization, Content-Type');res.setHeader('Access-Control-Allow-Methods','GET, POST, OPTIONS');
 if(req.method==='OPTIONS'){res.statusCode=204;return res.end();}
 if(req.url==='/api/ping'){res.statusCode=req.headers.authorization===`Bearer ${tokenAtual}`?200:401;return res.end('{}');}
 if(req.url==='/conexoes'){
  res.setHeader('content-type','text/html; charset=utf-8');
  return res.end(`<!doctype html><html lang="pt-BR"><body><p id="ext-estado" role="status">Extensão não encontrada</p>
   <button id="ext-conectar" hidden>Conectar extensão</button><details id="ext-instalar" open></details><input id="c-token" type="password" value="${tokenAtual}"></body></html>`);
 }
 if(req.url==='/api/x/conhecidos')res.end(JSON.stringify({links:[]}));
 else if(req.url==='/api/x/consultar')res.end(JSON.stringify({existente:true,categoria:'IA'}));
 else if(req.url==='/api/previa'){
  const item=JSON.parse(text);
  assert.ok(item.url==='https://x.com/teste/status/300'||item.url==='https://x.com/teste/status/301'||item.url==='https://x.com/teste/status/302'||item.url==='https://x.com/outra/status/303',item.url);
  previas.push(item);
  res.end(JSON.stringify({categorias:[]}));
 }
 else if(req.url==='/api/links'){const data=JSON.parse(text);sent.push(...data.itens);res.end(JSON.stringify({criado:data.itens.length,existente:0,ignorado:0,restaurado:0,invalido:0}));}
 else {res.statusCode=404;res.end('{}');}
});});
(async()=>{
 await new Promise(r=>server.listen(0,'127.0.0.1',r));
 const base=`http://127.0.0.1:${server.address().port}`;
 const context=await chromium.launchPersistentContext(profile,{
 executablePath:process.env.ACERVO_CHROMIUM,headless:true,
 args:[`--disable-extensions-except=${ROOT}/extension`,`--load-extension=${ROOT}/extension`],
 });
 try{
 await context.route('https://x.com/**',async route=>{
  const url=new URL(route.request().url());
  if(url.pathname==='/teste/status/300'){
   return route.fulfill({contentType:'text/html',body:`<!doctype html><html lang="pt-BR"><body>
    <article data-testid="tweet">
     <div data-testid="User-Name"><a href="/teste">Pessoa de teste</a><a href="/teste/status/300">Agora</a></div>
     <div data-testid="tweetText">Post de teste</div>
     <button data-testid="bookmark">Salvar post</button>
    </article>
   </body></html>`});
  }
  if(url.pathname==='/teste/status/301'){
   // Layout novo (sem data-testid): invólucro com data-href, cabeçalho x-middot-group,
   // texto com classes utilitárias e botão com data-engagement-action.
   return route.fulfill({contentType:'text/html',body:`<!doctype html><html lang="pt-BR"><body>
    <div role="link" data-href="/teste/status/301">
     <article class="group/post">
      <div class="x-middot-group"><a href="/teste">Pessoa de teste</a><span>@teste</span></div>
      <div dir="auto" class="whitespace-pre-wrap">Post de teste</div>
      <div role="group"><div data-engagement-action="bookmark"><button type="button">Salvar post</button></div></div>
     </article>
     <a aria-hidden="true" href="/teste/status/301"></a>
    </div>
   </body></html>`});
  }
  if(url.pathname==='/teste/status/302'){
   // Página de post no layout novo, variante sem enlace oculto nem invólucro:
   // o link fica no <a> da data/hora e das visualizações (aria-current="page").
   // O avatar traz <img alt="@teste">, que não pode virar o nome do autor.
   return route.fulfill({contentType:'text/html',body:`<!doctype html><html lang="pt-BR"><body>
    <article>
     <a href="/teste"><img alt="@teste" src="data:image/gif;base64,R0lGOD"></a>
     <a href="/teste">Pessoa de teste</a>
     <a href="/teste">@teste</a>
     <div dir="auto" class="whitespace-pre-wrap">Post de teste</div>
     <a href="/teste/status/302" aria-current="page">1:00 PM · 11 de dez. de 2026</a>
     <a href="/teste/status/302" aria-current="page">1.413Visualizações</a>
     <div role="group"><div data-engagement-action="bookmark"><button type="button">Salvar post</button></div></div>
    </article>
    <article>
     <div class="x-middot-group"><a href="/outra">Outra pessoa</a></div>
     <div dir="auto" class="whitespace-pre-wrap">Post incorporado</div>
     <a href="/outra/status/303">9:00 PM · 11 de dez. de 2026</a>
     <div role="group"><div data-engagement-action="bookmark"><button type="button">Salvar incorporado</button></div></div>
    </article>
   </body></html>`});
  }
  if(url.pathname.includes('/graphql/')){
   const cursor=JSON.parse(url.searchParams.get('variables')).cursor;
   requests.push(cursor||null);
   return route.fulfill({json:body(cursor?'200':'100',cursor?'':'next')});
  }
  return route.fulfill({contentType:'text/html',body:`<!doctype html><html lang="pt-BR"><body><h1>Itens salvos — cenário de teste</h1><script>fetch(${JSON.stringify(graph)},{headers:{authorization:'Bearer teste-local','x-csrf-token':'teste-csrf'}});</script></body></html>`});
 });
 await context.addCookies([{name:'twid',value:'u%3D42',domain:'.x.com',path:'/',secure:true,sameSite:'None'},{name:'ct0',value:'teste-csrf',domain:'.x.com',path:'/',secure:true,sameSite:'None'}]);
 const worker=context.serviceWorkers()[0]||await context.waitForEvent('serviceworker');
 const id=new URL(worker.url()).hostname;
 // Conexão com um clique, a partir da página Conexões, e reconexão depois que o token muda.
 for(const token of ['token-da-pagina','token-trocado']){
  tokenAtual=token;
  const conexoes=await context.newPage();await conexoes.goto(`${base}/conexoes`);
  await conexoes.getByRole('button',{name:'Conectar extensão'}).click();
  await conexoes.getByText('A extensão está conectada a esta galeria.').waitFor({timeout:3000});
  assert.deepEqual(await worker.evaluate(()=>chrome.storage.local.get(['base','token'])),{base,token});
  await conexoes.reload();
  await conexoes.getByText('A extensão está conectada a esta galeria.').waitFor({timeout:3000});
  assert.equal(await conexoes.getByRole('button',{name:'Conectar extensão'}).count(),0);
  await conexoes.close();
 }
 const post=await context.newPage();
 await post.goto('https://x.com/teste/status/300');
 await post.getByRole('button',{name:'Salvar post'}).click();
 await post.getByRole('combobox',{name:'Categoria'}).waitFor({timeout:3000});
 await post.getByRole('button',{name:'Não salvar'}).click();
 await post.close();
 const novo=await context.newPage();
 await novo.goto('https://x.com/teste/status/301');
 await novo.getByRole('button',{name:'Salvar post'}).click();
 await novo.getByRole('combobox',{name:'Categoria'}).waitFor({timeout:3000});
 await novo.getByRole('button',{name:'Não salvar'}).click();
 // O X real mantém data-engagement-action="bookmark" e só alterna aria-pressed, depois do clique.
 await novo.evaluate(()=>{const b=document.querySelector('[data-engagement-action] button');b.setAttribute('aria-pressed','true');b.addEventListener('click',()=>b.setAttribute('aria-pressed',String(b.getAttribute('aria-pressed')!=='true')));});
 await novo.getByRole('button',{name:'Salvar post'}).click();
 await novo.getByRole('button',{name:'Remover do Acervo'}).waitFor({timeout:3000});
 await novo.getByRole('button',{name:'Salvar post'}).click();
 await novo.getByRole('button',{name:'Não salvar'}).click();
 await novo.close();
 const focal=await context.newPage();
 await focal.goto('https://x.com/teste/status/302');
 await focal.getByRole('button',{name:'Salvar post'}).click();
 await focal.getByRole('combobox',{name:'Categoria'}).waitFor({timeout:3000});
 await focal.getByRole('button',{name:'Salvar incorporado'}).click();
 await focal.getByRole('combobox',{name:'Categoria'}).waitFor({timeout:3000});
 await focal.close();
 const x=await context.newPage();await x.goto('https://x.com/i/history');
 const popup=await context.newPage();await popup.goto(`chrome-extension://${id}/popup.html`);
 await popup.getByRole('button',{name:'Importar em segundo plano',exact:true}).waitFor();
 await popup.waitForFunction(()=>document.querySelector('#x-estado').textContent.includes('Pronta'));
 await popup.getByRole('button',{name:'Importar em segundo plano',exact:true}).click();
 await popup.getByRole('button',{name:'Pausar importação'}).waitFor();
 // Fecha a página do X e o popup: apenas o worker continua executando.
 await x.close();await popup.close();
 await new Promise(resolve=>setTimeout(resolve,6500));
 const job=await worker.evaluate(async()=> (await chrome.storage.local.get('importacaoX')).importacaoX);
 assert.equal(job.status,'concluido');assert.equal(job.criado,2);assert.equal(sent.length,2);
 const previaNovo=previas.find(p=>p.url==='https://x.com/teste/status/301');
 assert.ok(previaNovo,'o painel abriu no layout novo');
 assert.equal(previaNovo.autor,'Pessoa de teste (@teste)');
 assert.equal(previaNovo.texto,'Post de teste');
 const previaFocal=previas.find(p=>p.url==='https://x.com/teste/status/302');
 assert.ok(previaFocal,'o painel abriu no post com o link só na data/hora');
 assert.equal(previaFocal.autor,'Pessoa de teste (@teste)');
 assert.equal(previaFocal.texto,'Post de teste');
 const previaIncorporado=previas.find(p=>p.url==='https://x.com/outra/status/303');
 assert.ok(previaIncorporado,'o painel abriu no post incorporado');
 assert.equal(previaIncorporado.autor,'Outra pessoa (@outra)');
 assert.equal(previaIncorporado.texto,'Post incorporado');
 assert.deepEqual(requests,[null,null,'next']);
 assert.equal(sent[0].url,'https://x.com/teste/status/100');
 assert.equal(sent[1].url,'https://x.com/teste/status/200');
 const inspect=await context.newPage();await inspect.goto(`chrome-extension://${id}/popup.html`);
 await inspect.waitForFunction(()=>document.querySelector('#x-estado').textContent.includes('confirmou'));
 for(const [name,width,scheme] of [['mobile',390,'light'],['desktop',1280,'dark']]){
  await inspect.setViewportSize({width,height:844});await inspect.emulateMedia({colorScheme:scheme});
  await inspect.screenshot({path:`${artifacts}/depois-${name}.png`});
  assert.equal(await inspect.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
 }
 console.log(JSON.stringify({ok:true,posts:sent.length,paginas:job.lotes,abaXFechada:true,popupFechado:true,requests,artifacts}));
 }finally{await context.close();server.close();rmSync(profile,{recursive:true,force:true});}
})().catch(e=>{console.error(e);server.close();process.exitCode=1;});
