import { test, expect } from 'bun:test';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { webcrypto } from 'node:crypto';

const clone = value => structuredClone(value);
const template = 'https://x.com/i/api/graphql/query-real/Bookmarks?variables=%7B%22count%22%3A20%7D';
const page = (id, cursor = 'next') => ({data:{bookmark_timeline_v2:{timeline:{instructions:[
  {type:'TimelineAddEntries',entries:[
    {content:{itemContent:{tweet_results:{result:{rest_id:id, core:{user_results:{result:{legacy:{screen_name:'autor'}}}},legacy:{full_text:'Post',created_at:''}}}}}},
    {content:{cursorType:'Bottom',value:cursor}},
  ]},
]}}}});
function harness(shared) {
  const local = shared?.local || {base:'http://localhost:8420',token:'segredo-acervo'};
  const session = shared?.session || {sessaoImportacaoX:{conta:'42',url:template,headers:{authorization:'Bearer sessao-x','x-csrf-token':'csrf'}}};
  const replies = [];
  const sent = [];
  const fetched = [];
  const alarms = new Map();
  let account = '42';
  let csrf = 'csrf';
  let send = async (_, body) => ({criado:body.itens.length,existente:0,ignorado:0,invalido:0,restaurado:0});
  let known = [];
  const storage = object => ({
    get:async keys=>Object.fromEntries((Array.isArray(keys)?keys:[keys]).filter(k=>k in object).map(k=>[k,clone(object[k])])),
    set:async values=>Object.assign(object,clone(values)),
  });
  let startup;
  const ctx = vm.createContext({URL,Headers,Response,AbortSignal,TextEncoder,crypto:webcrypto,Date,
    setTimeout:()=>1,clearTimeout(){},
    fetch:async (url,opts)=>{fetched.push({url,opts});const reply=replies.shift();if(reply instanceof Error) throw reply;return typeof reply==='function'?reply():reply;},
    chamar:async (path,body)=>{if(path==='/api/x/conhecidos')return {links:known};sent.push(clone(body));return send(path,body);},
    chrome:{storage:{local:storage(local),session:storage(session)},cookies:{get:async ({name})=>({value:name==='twid'?`u%3D${account}`:csrf})},
      alarms:{create:async (name,value)=>alarms.set(name,value),clear:async name=>alarms.delete(name),onAlarm:{addListener(){}}},
      runtime:{onStartup:{addListener(fn){startup=fn;}}}},
  });
  for(const f of ['x-api.js','x-importacao.js'])vm.runInContext(readFileSync(`extension/${f}`,'utf8'),ctx);
  return {local,session,replies,sent,fetched,alarms, api:ctx.AcervoImportacao,
    account:value=>account=value,csrf:value=>csrf=value,send:value=>send=value,known:value=>known=value,startup:()=>startup(),
    due:()=>{local.importacaoX.proximo=0;},
  };
}
const json = body=>new Response(JSON.stringify(body),{headers:{'content-type':'application/json'}});

test('pagina fora da aba, evita duplicados por ID e só avança após a confirmação', async()=>{
  const h=harness();
  h.known([{url:'https://x.com/nome-antigo/status/100',removido:true}]);
  await h.api.iniciar();h.replies.push(json(page('100')));
  await h.api.executar();
  expect(h.sent).toHaveLength(0);
  expect(h.local.importacaoX.cursor).toBe('next');
  expect(h.local.importacaoX.ignorado).toBe(1);
  h.due();h.replies.push(json(page('200','')));
  h.send(async()=>{
    expect(h.local.importacaoX.cursor).toBe('next');
    expect(h.local.importacaoX.pendente.itens[0].url).toEndWith('/200');
    return {criado:1,existente:0,ignorado:0,invalido:0,restaurado:0};
  });
  await h.api.executar();
  expect(h.local.importacaoX.status).toBe('concluido');
  expect(h.local.importacaoX.lidos).toBe(2);
  expect(h.local.importacaoX.criado).toBe(1);
  expect(JSON.parse(new URL(h.fetched[1].url).searchParams.get('variables')).cursor).toBe('next');
  expect(h.fetched[0].opts.credentials).toBe('include');
  expect(JSON.stringify(h.local)).not.toContain('sessao-x');
  expect(JSON.stringify(h.local.importacaoX)).not.toContain('segredo-acervo');
  expect(JSON.stringify(h.sent)).not.toContain('csrf');
});

test('falha na galeria preserva lote; reiniciar worker não refaz a busca do X',async()=>{
  const h=harness();await h.api.iniciar();h.replies.push(json(page('100')));
  h.send(async()=>({erro:'Galeria indisponível'}));await h.api.executar();
  expect(h.local.importacaoX.status).toBe('pausado');
  expect(h.local.importacaoX.cursor).toBeNull();
  expect(h.local.importacaoX.pendente.itens).toHaveLength(1);
  const restarted=harness(h);await restarted.api.iniciar();await restarted.api.executar();
  expect(restarted.fetched).toHaveLength(0);
  expect(restarted.sent).toHaveLength(1);
  expect(restarted.local.importacaoX.cursor).toBe('next');
});

test.each([401,403,500])('HTTP %s pausa sem avançar cursor nem enviar posts',async status=>{
  const h=harness();await h.api.iniciar();h.replies.push(new Response('',{status}));await h.api.executar();
  expect(h.local.importacaoX.status).toBe('pausado');expect(h.local.importacaoX.cursor).toBeNull();expect(h.sent).toHaveLength(0);
});

test('429 respeita espera inclusive ao tentar recomeçar',async()=>{
  const h=harness();await h.api.iniciar();h.replies.push(new Response('',{status:429,headers:{'retry-after':'120'}}));await h.api.executar();
  expect(h.local.importacaoX.aguardarAte).toBeGreaterThan(Date.now()+110000);
  expect((await h.api.iniciar()).erro).toContain('espera');
  expect((await h.api.iniciar(true)).erro).toContain('espera');
  expect(h.fetched).toHaveLength(1);
});

test('mudança de conta, cookie ou destino bloqueia retomada sem perder progresso',async()=>{
  const h=harness();await h.api.iniciar();await h.api.pausar();
  h.account('99');expect((await h.api.iniciar()).erro).toContain('conta');
  h.account('42');h.csrf('nova');expect((await h.api.iniciar()).erro).toContain('atualizada');
  h.csrf('csrf');h.local.base='https://outra.test';expect((await h.api.iniciar()).erro).toContain('conexão');
  expect(h.fetched).toHaveLength(0);
});

test('resposta incompleta da galeria não avança; confirmação parcial fica pendente',async()=>{
  const h=harness();await h.api.iniciar();h.replies.push(json(page('100')));h.send(async()=>({criado:0}));await h.api.executar();
  expect(h.local.importacaoX.status).toBe('pausado');expect(h.local.importacaoX.pendente.itens).toHaveLength(1);expect(h.local.importacaoX.cursor).toBeNull();
});

test('cursor em ciclo e lote ambíguo nunca declaram conclusão',async()=>{
  const h=harness();await h.api.iniciar();h.local.importacaoX.cursores=['ciclo'];h.replies.push(json(page('100','ciclo')));await h.api.executar();
  expect(h.local.importacaoX.status).toBe('pausado');expect(h.sent).toHaveLength(0);
  await h.api.iniciar();h.replies.push(json({data:{bookmark_timeline_v2:{timeline:{instructions:[]}}}}));await h.api.executar();
  expect(h.local.importacaoX.status).toBe('pausado');expect(h.local.importacaoX.mensagem).toContain('vazio');
});

test('pausa durante consulta não envia lote; reabrir navegador exige sessão nova',async()=>{
  const h=harness();await h.api.iniciar();
  h.replies.push(async()=>{await h.api.pausar();return json(page('100'));});await h.api.executar();
  expect(h.sent).toHaveLength(0);expect(h.local.importacaoX.cursor).toBeNull();
  await h.api.iniciar();delete h.session.sessaoImportacaoX;
  h.startup();await new Promise(resolve=>setTimeout(resolve,0));
  expect(h.local.importacaoX.status).toBe('pausado');expect((await h.api.iniciar()).erro).toContain('recarregue');
});

test('captura aceita só origem e endpoint permitidos; segredos ficam em storage.session',async()=>{
  const h=harness();delete h.session.sessaoImportacaoX;
  const msg={url:template,headers:{authorization:'Bearer novo','x-csrf-token':'csrf',cookie:'NÃO-COPIAR','x-client-transaction-id':'NÃO-COPIAR'}};
  await h.api.capturar(msg,{url:'https://evil.test/',tab:{id:1}});expect(h.session.sessaoImportacaoX).toBeUndefined();
  await h.api.capturar({...msg,url:template.replace('Bookmarks','Likes')},{url:'https://x.com/i/history',tab:{id:1}});expect(h.session.sessaoImportacaoX).toBeUndefined();
  await h.api.capturar(msg,{url:'https://x.com/i/history',tab:{id:1}});
  expect(h.session.sessaoImportacaoX.headers).toEqual({authorization:'Bearer novo','x-csrf-token':'csrf'});
  expect(JSON.stringify(h.local)).not.toContain('Bearer novo');
});

test('lote maior que 200 mantém checkpoint entre os envios',async()=>{
  const h=harness();await h.api.iniciar();
  const data=page('100');
  const entries=data.data.bookmark_timeline_v2.timeline.instructions[0].entries;
  const original=entries[0];
  entries.splice(0,1,...Array.from({length:201},(_,i)=>{
    const entry=clone(original);entry.content.itemContent.tweet_results.result.rest_id=String(100+i);return entry;
  }));
  h.replies.push(json(data));
  let calls=0;
  h.send(async(_,body)=>{calls++;if(calls===2)return {erro:'Conexão interrompida'};return {criado:body.itens.length,existente:0,ignorado:0,invalido:0,restaurado:0};});
  await h.api.executar();
  expect(h.local.importacaoX.criado).toBe(200);
  expect(h.local.importacaoX.pendente.itens).toHaveLength(1);
  expect(h.local.importacaoX.cursor).toBeNull();
  const restarted=harness(h);await restarted.api.iniciar();await restarted.api.executar();
  expect(restarted.sent[0].itens).toHaveLength(1);
  expect(restarted.local.importacaoX.criado).toBe(201);
  expect(restarted.local.importacaoX.lidos).toBe(201);
});

test('pausar durante confirmação preserva o resultado e permite retomar',async()=>{
  const h=harness();await h.api.iniciar();h.replies.push(json(page('100')));
  h.send(async()=>{await h.api.pausar();return {criado:1,existente:0,ignorado:0,invalido:0,restaurado:0};});
  await h.api.executar();
  expect(h.local.importacaoX.status).toBe('pausado');
  expect(h.local.importacaoX.criado).toBe(1);
  expect(h.local.importacaoX.pendente.itens).toHaveLength(0);
  await h.api.iniciar();await h.api.executar();
  expect(h.fetched).toHaveLength(1);
  expect(h.sent).toHaveLength(1);
  expect(h.local.importacaoX.cursor).toBe('next');
});

test('Retry-After em data HTTP mantém o prazo e iniciar simultâneo é bloqueado',async()=>{
  const h=harness();
  const [first,second]=await Promise.all([h.api.iniciar(),h.api.iniciar()]);
  expect(first.status).toBe('rodando');expect(second.erro).toContain('iniciada');
  const date=new Date(Date.now()+180000).toUTCString();
  h.replies.push(new Response('',{status:429,headers:{'retry-after':date}}));await h.api.executar();
  expect(h.local.importacaoX.aguardarAte).toBe(Date.parse(date));
});
