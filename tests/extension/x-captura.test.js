import { test, expect } from 'bun:test';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

function setup() {
  const messages=[];
  let status=200;
  class XHR {
    open() {} setRequestHeader() {}
    addEventListener(_,cb) { this.cb=cb; }
    send() {this.status=status;this.cb?.();}
  }
  const window={fetch:async()=>new Response('',{status}),postMessage:(msg)=>messages.push(msg)};
  const ctx=vm.createContext({window,location:{origin:'https://x.com'},Headers,Request,URL,XMLHttpRequest:XHR});
  vm.runInContext(readFileSync('extension/x-captura.js','utf8'),ctx);
  return {window,XHR,messages,status:n=>status=n};
}
const url='https://x.com/i/api/graphql/query/Bookmarks?variables=%7B%7D';
const headers={Authorization:'Bearer teste','X-Csrf-Token':'csrf',Cookie:'secreto','X-Client-Transaction-Id':'descartar'};
test('observa fetch sem consumir resposta e captura só os headers necessários',async()=>{
  const h=setup();const r=await h.window.fetch(url,{headers});
  expect(r.status).toBe(200);expect(r.bodyUsed).toBe(false);
  expect(h.messages[0].headers).toEqual({authorization:'Bearer teste','x-csrf-token':'csrf'});
  await h.window.fetch(new Request(url,{headers}));expect(h.messages).toHaveLength(2);
  await h.window.fetch(url.replace('Bookmarks','Likes'),{headers});
  await h.window.fetch(url.replace('x.com','evil.test'),{headers});
  h.status(403);await h.window.fetch(url,{headers});expect(h.messages).toHaveLength(2);
});
test('observa XMLHttpRequest sem mudar o envio',()=>{
  const h=setup();const xhr=new h.XHR();xhr.open('GET',url);
  for(const [k,v] of Object.entries(headers))xhr.setRequestHeader(k,v);
  xhr.send();expect(h.messages).toHaveLength(1);
  expect(h.messages[0].headers).toEqual({authorization:'Bearer teste','x-csrf-token':'csrf'});
});
