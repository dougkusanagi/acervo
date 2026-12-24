// Serviço de sincronização do Acervo. É o único que acessa o banco D1: os aparelhos entram com
// e-mail e senha e recebem uma sessão, que só alcança os dados da própria conta.
//
// O plano gratuito dá 10 ms de CPU por pedido, e o PBKDF2 da senha custa muito mais. Por isso o
// aparelho calcula o PBKDF2 e envia o resultado ("derivada"); a senha nunca chega aqui.

const JANELA = 15 * 60;
const LIMITE_IP = 10;
const LIMITE_CONTA = 30;
const SESSAO_DIAS = 180;
const ITERACOES = 200_000;
const CORPO_MAX = 1_900_000; // o D1 aceita até 2 MB por parâmetro
const ITENS_MAX = 200;
const EMAIL = /^[^@\s]+@[^@\s]+\.[^@\s]+$/;
const HEX64 = /^[0-9a-f]{64}$/;
const DATA = /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(\.\d+)?(Z|[+-]\d\d:\d\d)$/;

class Erro extends Error {
  constructor(status, codigo, mensagem) { super(mensagem); Object.assign(this, { status, codigo }); }
}
const invalido = (o) => new Erro(400, 'invalido', `Pedido inválido: ${o}.`);
const credenciais = () => new Erro(401, 'credenciais', 'E-mail ou senha incorretos.');
const semSessao = () => new Erro(401, 'sessao', 'A sessão deste aparelho terminou. Entre de novo.');

const responder = (dados, status = 200) => new Response(JSON.stringify(dados), {
  status, headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
});
const agora = () => Math.floor(Date.now() / 1000);
const agoraIso = () => new Date().toISOString().replace(/\.\d+Z$/, '+00:00');
const bytes = (t) => new TextEncoder().encode(t);
const hex = (b) => [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, '0')).join('');
const sha256 = async (t) => hex(await crypto.subtle.digest('SHA-256', bytes(t)));

function iguais(a, b) {
  const x = bytes(a), y = bytes(b);
  return x.length === y.length && crypto.subtle.timingSafeEqual(x, y);
}

async function lerCorpo(req) {
  const texto = await req.text();
  if (bytes(texto).length > CORPO_MAX) throw new Erro(413, 'grande', 'Pedido grande demais. Envie menos itens por vez.');
  let corpo;
  try { corpo = JSON.parse(texto); } catch { throw invalido('o corpo não é JSON'); }
  if (!corpo || typeof corpo !== 'object' || Array.isArray(corpo)) throw invalido('o corpo não é um objeto');
  return corpo;
}

const normalizarEmail = (v) => (typeof v === 'string' ? v.trim().toLowerCase() : '');

// ---------- senha ----------

// Dois formatos em contas.senha_hash: "pbkdf2_sha256$n$sal$derivada", criado pelos aparelhos, e
// "pbkdf2_sha256_sha256$n$sal$sha256(derivada)", criado aqui, com o qual o banco sozinho não basta para entrar.
function lerHash(armazenado) {
  const [formato, iteracoes, sal, valor] = String(armazenado).split('$');
  return { formato, iteracoes: Number(iteracoes), sal, valor };
}

async function senhaConfere(armazenado, derivada) {
  if (typeof derivada !== 'string' || !HEX64.test(derivada)) return false;
  const h = lerHash(armazenado);
  if (h.formato === 'pbkdf2_sha256') return iguais(await sha256(derivada), await sha256(h.valor));
  if (h.formato === 'pbkdf2_sha256_sha256') return iguais(await sha256(derivada), h.valor);
  return false;
}

async function salDe(env, email) {
  if (!env.SAL_SEGREDO) throw new Error('SAL_SEGREDO não configurado');
  const conta = await env.DB.prepare('SELECT senha_hash FROM contas WHERE email = ?1').bind(email).first();
  if (conta) {
    const { sal, iteracoes } = lerHash(conta.senha_hash);
    return { sal, iteracoes };
  }
  // E-mail desconhecido recebe um sal fixo e plausível, para não revelar quais contas existem.
  const chave = await crypto.subtle.importKey('raw', bytes(env.SAL_SEGREDO), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return { sal: hex(await crypto.subtle.sign('HMAC', chave, bytes(email))).slice(0, 32), iteracoes: ITERACOES };
}

// Conta a tentativa antes de conferir a senha: pedidos simultâneos não passam do limite.
async function contarTentativa(env, chave, limite) {
  const t = agora();
  const linha = await env.DB.prepare(
    `INSERT INTO tentativas (chave, inicio, total) VALUES (?1, ?2, 1)
     ON CONFLICT(chave) DO UPDATE SET
       total = CASE WHEN inicio <= ?3 THEN 1 ELSE total + 1 END,
       inicio = CASE WHEN inicio <= ?3 THEN ?2 ELSE inicio END
     RETURNING total`,
  ).bind(chave, t, t - JANELA).first();
  if (linha.total > limite) throw new Erro(429, 'espera', 'Muitas tentativas. Aguarde 15 minutos e tente de novo.');
}

function origem(req) {
  const ip = req.headers.get('cf-connecting-ip') || 'local';
  return ip.includes(':') ? ip.split(':').slice(0, 4).join(':') : ip; // IPv6: a rede /64 inteira
}

// ---------- sessão ----------

async function entrar(req, env) {
  const corpo = await lerCorpo(req);
  const email = normalizarEmail(corpo.email);
  const chaves = [`ip:${origem(req)}`, `conta:${await sha256(email)}`];
  await contarTentativa(env, chaves[0], LIMITE_IP);
  await contarTentativa(env, chaves[1], LIMITE_CONTA);
  const conta = await env.DB.prepare('SELECT id, email, senha_hash FROM contas WHERE email = ?1').bind(email).first();
  if (!conta || !(await senhaConfere(conta.senha_hash, corpo.derivada))) throw credenciais();

  const sessao = btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32))))
    .replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  const t = agora();
  await env.DB.batch([
    env.DB.prepare('INSERT INTO sessoes (codigo_hash, conta_id, aparelho, criada_em, usada_em) VALUES (?1, ?2, ?3, ?4, ?4)')
      .bind(await sha256(sessao), conta.id, String(corpo.aparelho || '').slice(0, 80), t),
    env.DB.prepare('DELETE FROM sessoes WHERE usada_em < ?1').bind(t - SESSAO_DIAS * 86400),
    env.DB.prepare('DELETE FROM tentativas WHERE chave IN (?1, ?2) OR inicio < ?3').bind(...chaves, t - JANELA),
  ]);
  return { sessao, conta: { id: conta.id, email: conta.email } };
}

async function autenticar(req, env) {
  const codigo = (req.headers.get('authorization') || '').replace(/^Bearer /, '');
  if (!codigo) throw semSessao();
  const t = agora();
  const s = await env.DB.prepare(
    `SELECT s.codigo_hash, s.usada_em, c.id, c.email, c.senha_hash FROM sessoes s
     JOIN contas c ON c.id = s.conta_id WHERE s.codigo_hash = ?1 AND s.usada_em >= ?2`,
  ).bind(await sha256(codigo), t - SESSAO_DIAS * 86400).first();
  if (!s) throw semSessao();
  if (s.usada_em < t - 86400) {
    await env.DB.prepare('UPDATE sessoes SET usada_em = ?1 WHERE codigo_hash = ?2').bind(t, s.codigo_hash).run();
  }
  return s;
}

async function sair(req, env, s) {
  await env.DB.prepare('DELETE FROM sessoes WHERE codigo_hash = ?1').bind(s.codigo_hash).run();
  return { ok: true };
}

// Troca o e-mail, a senha ou os dois. Uma senha nova encerra as sessões dos outros aparelhos.
async function alterarConta(req, env, s) {
  const corpo = await lerCorpo(req);
  const chave = `alterar:${s.id}`;
  await contarTentativa(env, chave, LIMITE_IP);
  if (!(await senhaConfere(s.senha_hash, corpo.derivada))) throw new Erro(403, 'senha_atual', 'A senha atual está incorreta.');
  const email = corpo.email === undefined ? s.email : normalizarEmail(corpo.email);
  if (!EMAIL.test(email) || email.length > 120) throw new Erro(400, 'email', 'Informe um endereço de e-mail válido.');
  let hash = s.senha_hash;
  const comandos = [env.DB.prepare('DELETE FROM tentativas WHERE chave = ?1').bind(chave)];
  if (corpo.nova !== undefined) {
    const { sal, iteracoes, derivada } = corpo.nova || {};
    if (!/^[0-9a-f]{32}$/.test(sal) || iteracoes !== ITERACOES || !HEX64.test(derivada)) throw invalido('nova senha');
    hash = `pbkdf2_sha256_sha256$${iteracoes}$${sal}$${await sha256(derivada)}`;
    comandos.push(env.DB.prepare('DELETE FROM sessoes WHERE conta_id = ?1 AND codigo_hash <> ?2').bind(s.id, s.codigo_hash));
  }
  const dono = await env.DB.prepare('SELECT id FROM contas WHERE email = ?1').bind(email).first();
  if (dono && dono.id !== s.id) throw new Erro(409, 'email_em_uso', 'Este e-mail já é de outra conta.');
  // Só grava se a senha não mudou desde a conferência.
  comandos.unshift(env.DB.prepare('UPDATE contas SET email = ?1, senha_hash = ?2, atualizado_em = ?3 WHERE id = ?4 AND senha_hash = ?5')
    .bind(email, hash, agoraIso(), s.id, s.senha_hash));
  await env.DB.batch(comandos);
  return { conta: { id: s.id, email } };
}

// ---------- dados ----------

async function estado(req, env, s) {
  const [categorias, links] = await env.DB.batch([
    env.DB.prepare('SELECT uid, nome, descricao, atualizado_em, excluido_em FROM categorias WHERE conta_id = ?1').bind(s.id),
    env.DB.prepare('SELECT url, atualizado_em FROM links WHERE conta_id = ?1').bind(s.id),
  ]);
  return { conta: { id: s.id, email: s.email }, categorias: categorias.results, links: links.results };
}

const texto = (max, padrao = '') => (v) => (v == null ? padrao : String(v).slice(0, max));
const exigir = (max) => (v, campo) => {
  if (typeof v !== 'string' || !v || v.length > max) throw invalido(campo);
  return v;
};
const data = (v, campo) => { if (typeof v !== 'string' || !DATA.test(v)) throw invalido(campo); return v; };
const dataOuNulo = (v, campo) => (v == null || v === '' ? null : data(v, campo));

const TABELAS = {
  categorias: {
    chave: 'uid',
    // Outra conta pode ter o mesmo uid: nunca altera a linha dela.
    protecao: 'categorias.conta_id = excluded.conta_id AND ',
    campos: {
      uid: exigir(80), nome: exigir(200), descricao: texto(1000), atualizado_em: data, excluido_em: dataOuNulo,
    },
  },
  links: {
    chave: 'conta_id, url',
    protecao: '',
    campos: {
      url: exigir(8000), dominio: texto(300), titulo: texto(1000), texto: texto(20000), autor: texto(500),
      imagem: texto(4000), origem: texto(40, 'manual'), publicado_em: texto(80, null), criado_em: data,
      atualizado_em: data, excluido_em: dataOuNulo, estado: texto(20, 'novo'), aviso: texto(1000),
      categoria_uid: texto(80, null), confianca: (v) => (typeof v === 'number' ? v : null),
      categoria_manual: (v) => (v ? 1 : 0),
    },
  },
};

// Um só parâmetro JSON por pedido: o D1 limita a 100 parâmetros por consulta.
const gravar = (tabela) => async (req, env, s) => {
  const { itens } = await lerCorpo(req);
  if (!Array.isArray(itens) || itens.length > ITENS_MAX) throw invalido(`envie até ${ITENS_MAX} itens por vez`);
  const { campos, chave, protecao } = TABELAS[tabela];
  const nomes = Object.keys(campos);
  const linhas = itens.map((item) => {
    if (!item || typeof item !== 'object') throw invalido('item');
    return Object.fromEntries(nomes.map((n) => [n, campos[n](item[n], n)]));
  });
  if (linhas.length) {
    await env.DB.prepare(
      `INSERT INTO ${tabela} (conta_id, ${nomes.join(', ')})
       SELECT ?1, ${nomes.map((n) => `json_extract(value, '$.${n}')`).join(', ')} FROM json_each(?2) WHERE true
       ON CONFLICT(${chave}) DO UPDATE SET ${nomes.filter((n) => n !== 'uid' && n !== 'url' && n !== 'criado_em').map((n) => `${n} = excluded.${n}`).join(', ')}
       WHERE ${protecao}excluded.atualizado_em > ${tabela}.atualizado_em`,
    ).bind(s.id, JSON.stringify(linhas)).run();
  }
  return { ok: true };
};

async function buscarLinks(req, env, s) {
  const { urls } = await lerCorpo(req);
  if (!Array.isArray(urls) || urls.length > ITENS_MAX || !urls.every((u) => typeof u === 'string')) throw invalido('urls');
  const { results } = await env.DB.prepare(
    `SELECT ${Object.keys(TABELAS.links.campos).join(', ')} FROM links
     WHERE conta_id = ?1 AND url IN (SELECT value FROM json_each(?2))`,
  ).bind(s.id, JSON.stringify(urls)).all();
  return { links: results };
}

// ---------- rotas ----------

const PUBLICAS = {
  'GET /': async () => ({ servico: 'acervo-nuvem' }),
  'POST /v1/sal': async (req, env) => salDe(env, normalizarEmail((await lerCorpo(req)).email)),
  'POST /v1/entrar': entrar,
};
const COM_SESSAO = {
  'POST /v1/sair': sair,
  'POST /v1/conta': alterarConta,
  'GET /v1/estado': estado,
  'POST /v1/categorias': gravar('categorias'),
  'POST /v1/links': gravar('links'),
  'POST /v1/links/buscar': buscarLinks,
};

export default {
  async fetch(req, env) {
    try {
      const url = new URL(req.url);
      if (url.protocol !== 'https:' && !['localhost', '127.0.0.1'].includes(url.hostname)) {
        throw new Erro(403, 'https', 'Use https.');
      }
      const rota = `${req.method} ${url.pathname}`;
      if (Object.hasOwn(PUBLICAS, rota)) return responder(await PUBLICAS[rota](req, env));
      if (!Object.hasOwn(COM_SESSAO, rota)) throw new Erro(404, 'rota', 'Endereço não encontrado.');
      return responder(await COM_SESSAO[rota](req, env, await autenticar(req, env)));
    } catch (e) {
      if (e instanceof Erro) return responder({ erro: e.message, codigo: e.codigo }, e.status);
      console.error(e);
      return responder({ erro: 'O serviço falhou. Tente de novo em instantes.', codigo: 'interno' }, 500);
    }
  },
};
