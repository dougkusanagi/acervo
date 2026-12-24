// Um lote por execução. O lote fica salvo antes do envio e o cursor só avança após confirmação.
(() => {
  const JOB = 'importacaoX';
  const SESSION = 'sessaoImportacaoX';
  const ALARM = 'acervo-importacao-x';
  let executando = false;
  let iniciando = false;
  let timer;
  let cache;
  const ler = async () => (await chrome.storage.local.get(JOB))[JOB];
  const salvar = job => chrome.storage.local.set({ [JOB]: job });
  const sessao = async () => (await chrome.storage.session.get(SESSION))[SESSION];
  const configuracao = () => chrome.storage.local.get(['base', 'token']);
  const assinatura = async token => [...new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(token || '')))]
    .map(b => b.toString(16).padStart(2, '0')).join('');
  const conta = async () => {
    const c = await chrome.cookies.get({ url: 'https://x.com', name: 'twid' });
    try { return decodeURIComponent(c?.value || '').match(/^u=(\d+)$/)?.[1]; } catch { return undefined; }
  };
  function agendar(job) {
    clearTimeout(timer);
    if (job?.status !== 'rodando') return;
    // O alarme sobrevive à suspensão do worker; o timer reduz a espera enquanto ele está ativo.
    const atraso = Math.max(0, (job.proximo || 0) - Date.now());
    chrome.alarms.create(ALARM, { when: Date.now() + Math.max(atraso, 30000) });
    timer = setTimeout(() => executar(), atraso);
  }
  async function pausar(mensagem) {
    const job = await ler();
    if (!job) return;
    job.status = 'pausado';
    job.mensagem = mensagem;
    await salvar(job);
    clearTimeout(timer);
    await chrome.alarms.clear(ALARM);
  }
  async function contexto(job) {
    const config = await configuracao();
    if (config.base !== job.base || await assinatura(config.token) !== job.destino) {
      throw new Error('A conexão com a galeria mudou. Restaure a conexão anterior para retomar ou comece uma nova importação.');
    }
    const s = await sessao();
    if (!s || await conta() !== job.conta || s.conta !== job.conta) {
      throw new Error('A sessão ou a conta do X mudou. Abra os itens salvos da conta original e retome.');
    }
    const csrf = await chrome.cookies.get({ url: 'https://x.com', name: 'ct0' });
    if (!csrf?.value || csrf.value !== s.headers['x-csrf-token']) {
      throw new Error('A sessão do X precisa ser atualizada. Recarregue seus itens salvos e retome.');
    }
    return s;
  }
  async function capturar(msg, sender) {
    if (!sender.tab || !sender.url?.startsWith('https://x.com/') || !AcervoX.requisicao(msg.url)) return;
    const headers = {};
    for (const k of ['authorization', 'x-csrf-token', 'x-twitter-active-user', 'x-twitter-auth-type', 'x-twitter-client-language']) {
      if (typeof msg.headers?.[k] === 'string' && msg.headers[k].length < 4096) headers[k] = msg.headers[k];
    }
    if (!headers.authorization?.startsWith('Bearer ') || !headers['x-csrf-token']) return;
    const id = await conta();
    const csrf = await chrome.cookies.get({ url: 'https://x.com', name: 'ct0' });
    if (!id || csrf?.value !== headers['x-csrf-token']) return;
    // Credenciais exclusivamente na memória de sessão do navegador; nunca no banco ou storage.local.
    await chrome.storage.session.set({ [SESSION]: { conta: id, url: msg.url, headers } });
  }
  async function iniciar(reiniciar = false) {
    if (iniciando) return { erro: 'Uma importação já está sendo iniciada. Aguarde um momento.' };
    iniciando = true;
    try { return await preparar(reiniciar); } finally { iniciando = false; }
  }
  async function preparar(reiniciar = false) {
    if (executando) return { erro: 'Aguarde o lote atual terminar antes de iniciar ou retomar.' };
    let job = await ler();
    if (job?.status === 'rodando') return publico(job);
    const s = await sessao();
    if (!s) return { erro: 'Abra x.com/i/history em Itens salvos e recarregue a página uma vez. Depois volte à extensão.' };
    const config = await configuracao();
    if (!config.base || !config.token) return { erro: 'A extensão ainda não está conectada. Abra a página Conexões da galeria e clique em Conectar extensão.' };
    if (job?.aguardarAte > Date.now()) return { erro: 'O X pediu uma espera. Aguarde o horário indicado antes de retomar.' };
    if (reiniciar || !job || job.status === 'concluido') {
      job = { id: crypto.randomUUID(), conta: s.conta, base: config.base, destino: await assinatura(config.token),
        cursor: null, cursores: [], lidos: 0, criado: 0, existente: 0, ignorado: 0, lotes: 0 };
    }
    try { await contexto(job); } catch (e) { return { erro: e.message }; }
    job.status = 'rodando';
    job.mensagem = '';
    job.proximo = Date.now();
    await salvar(job);
    agendar(job);
    return publico(job);
  }
  function publico(job) {
    if (!job) return { status: 'novo' };
    const { status, mensagem, lidos, criado, existente, ignorado, lotes, proximo } = job;
    return { status, mensagem, lidos, criado, existente, ignorado, lotes, proximo };
  }
  async function executar() {
    if (executando) return;
    executando = true;
    let job;
    try {
      job = await ler();
      if (job?.status !== 'rodando') return;
      if (job.proximo > Date.now()) { agendar(job); return; }
      // Deixa um alarme de recuperação antes de qualquer rede.
      await chrome.alarms.create(ALARM, { when: Date.now() + 60000 });
      const s = await contexto(job);
      if (!cache || cache.base !== job.base || cache.conta !== job.conta) {
        const r = await chamar('/api/x/conhecidos', {}, 20000);
        if (r.erro || !Array.isArray(r.links)) throw new Error(r.erro || 'Atualize o Acervo antes de importar. Não foi possível consultar os posts conhecidos.');
        cache = { base: job.base, conta: job.conta, ids: new Map(r.links.map(p => [AcervoX.idPost(p.url), p.removido])) };
      }
      if (!job.pendente) {
        const response = await fetch(AcervoX.endereco(s.url, job.cursor), {
          headers: s.headers, credentials: 'include', redirect: 'error', signal: AbortSignal.timeout(20000),
        });
        if (response.status === 429) {
          const header = response.headers.get('retry-after');
          const retry = header && Number.isFinite(Number(header)) ? Date.now() + Number(header) * 1000 : Date.parse(header || '') || 0;
          const reset = Number(response.headers.get('x-rate-limit-reset')) * 1000;
          job.proximo = Math.max(Date.now() + 60000, reset || 0, retry);
          const atual = await ler();
          job.status = atual.status;
          job.aguardarAte = job.proximo;
          await salvar(job);
          throw new Error(`O X limitou as consultas. Retome após ${new Date(job.proximo).toLocaleString('pt-BR')}.`);
        }
        if ([401, 403].includes(response.status)) throw new Error('O X recusou a sessão ou esta forma de consulta. Abra os itens salvos, recarregue e tente retomar.');
        if (!response.ok) throw new Error(`O X não conseguiu carregar o lote (${response.status}). Tente retomar mais tarde.`);
        const page = AcervoX.pagina(await response.json(), job.cursor);
        if (page.cursor && job.cursores.includes(page.cursor)) throw new Error('O X repetiu uma página anterior. A importação foi pausada para evitar um ciclo.');
        const atual = await ler();
        if (atual.id !== job.id || atual.status !== 'rodando') return;
        const itens = [];
        let existente = 0, ignorado = 0;
        for (const item of page.itens) {
          const id = AcervoX.idPost(item.url);
          if (cache.ids.has(id)) { cache.ids.get(id) ? ignorado++ : existente++; }
          else itens.push({ ...item, ordem: job.lidos + existente + ignorado + itens.length });
        }
        job.pendente = { itens, cursor: page.cursor, terminou: page.terminou, lidos: page.itens.length, existente, ignorado };
        await salvar(job);
      }
      const pending = job.pendente;
      // O servidor aceita no máximo 200 por envio; cada resposta confirmada vira um checkpoint.
      while (pending.itens.length) {
        const atual = await ler();
        if (atual.id !== job.id || atual.status !== 'rodando') return;
        await contexto(job);
        const batch = pending.itens.slice(0, 200);
        const result = await chamar('/api/links', { itens: batch, origem: 'x_salvos' }, 20000);
        if (result.erro) throw new Error(result.erro);
        const campos = ['criado', 'existente', 'ignorado', 'restaurado', 'invalido'];
        if (!campos.every(k => Number.isInteger(result[k]) && result[k] >= 0) || campos.reduce((n, k) => n + result[k], 0) !== batch.length || result.invalido || result.restaurado) {
          throw new Error('A galeria não confirmou todos os posts do lote. O lote foi preservado para retomar.');
        }
        const latest = await ler();
        if (latest.id !== job.id) return;
        for (const k of ['criado', 'existente', 'ignorado']) job[k] += result[k];
        for (const p of batch) cache.ids.set(AcervoX.idPost(p.url), false);
        pending.itens = pending.itens.slice(batch.length);
        job.status = latest.status;
        job.mensagem = latest.mensagem;
        await salvar(job);
        if (job.status !== 'rodando') return;
      }
      const latest = await ler();
      if (latest.id !== job.id) return;
      job.lidos += pending.lidos;
      job.existente += pending.existente;
      job.ignorado += pending.ignorado;
      job.lotes++;
      job.cursor = pending.cursor;
      if (job.cursor) job.cursores.push(job.cursor);
      job.status = latest.status === 'pausado' ? 'pausado' : pending.terminou ? 'concluido' : 'rodando';
      job.mensagem = latest.mensagem;
      delete job.pendente;
      job.proximo = Date.now() + 5000;
      await salvar(job);
      if (job.status === 'rodando') agendar(job);
      else await chrome.alarms.clear(ALARM);
    } catch (e) {
      // Não persiste respostas, URLs ou mensagens de erro que possam conter segredos.
      await pausar(e.name === 'TimeoutError' || e.name === 'AbortError'
        ? 'A consulta demorou demais. O progresso foi salvo; tente retomar.'
        : e instanceof SyntaxError ? 'O X devolveu uma resposta inesperada. O progresso foi salvo.'
        : e.message?.startsWith('Failed to fetch') ? 'A conexão falhou. Confira sua conexão e retome.'
        : e.message || 'A importação foi pausada. Tente retomar.');
    } finally { executando = false; }
  }
  chrome.alarms.onAlarm.addListener(alarm => { if (alarm.name === ALARM) executar(); });
  chrome.runtime.onStartup.addListener(() => {
    // storage.session é apagado ao fechar o navegador: requer capturar a sessão outra vez.
    ler().then(job => { if (job?.status === 'rodando') pausar('O navegador foi reiniciado. Abra os itens salvos do X, recarregue e retome.'); });
  });
  globalThis.AcervoImportacao = {
    capturar, iniciar, executar,
    pausar: () => pausar('Pausada por você. O progresso está salvo.'),
    status: async () => ({ ...publico(await ler()), sessao: Boolean(await sessao()) }),
  };
})();
