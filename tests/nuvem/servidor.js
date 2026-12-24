// Serviço real da nuvem com um D1 em memória, para os testes do servidor local.
// /_zerar e /_sql existem só aqui.
import servico from '../../nuvem/src/index.js';
import { criarD1 } from './d1-local.js';

let env;
const zerar = () => { env = { DB: criarD1(), SAL_SEGREDO: 'segredo-de-teste' }; };
zerar();
const s = Bun.serve({
  port: 0, hostname: '127.0.0.1',
  async fetch(req) {
    const { pathname } = new URL(req.url);
    if (pathname === '/_zerar') { zerar(); return Response.json({}); }
    if (pathname === '/_sql') {
      const { sql, params } = await req.json();
      return Response.json(env.DB.db.query(sql).all(...params));
    }
    return servico.fetch(req, env);
  },
});
console.log(s.port);
// Sai junto com os testes, mesmo se eles forem interrompidos.
process.stdin.on('end', () => process.exit(0)).resume();
