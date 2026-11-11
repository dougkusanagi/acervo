// Formato das requisições e respostas do X; não contém credenciais nem endpoints fixos.
(() => {
  const operacoes = new Set(['Bookmarks', 'BookmarksTimeline', 'BookmarkSearchTimeline']);
  function requisicao(raw) {
    try {
      const url = new URL(raw);
      if (url.origin !== 'https://x.com' || !/^\/(i\/api|api)\/graphql\/[^/]+\/[^/]+$/.test(url.pathname)) return null;
      if (!operacoes.has(url.pathname.split('/').at(-1))) return null;
      const vars = JSON.parse(url.searchParams.get('variables'));
      if (!vars || typeof vars !== 'object' || Array.isArray(vars) || vars.folderId || vars.folder_id || vars.query) return null;
      return { url, vars };
    } catch { return null; }
  }
  function endereco(template, cursor) {
    const r = requisicao(template);
    if (!r) throw new Error('A requisição dos itens salvos mudou. Abra o X e carregue a lista novamente.');
    delete r.vars.cursor;
    if (cursor) r.vars.cursor = cursor;
    r.url.searchParams.set('variables', JSON.stringify(r.vars));
    return r.url.href;
  }
  function idPost(url) {
    try {
      const u = new URL(url);
      return ['x.com', 'twitter.com'].includes(u.hostname) ? u.pathname.match(/\/status\/(\d+)/)?.[1] : null;
    } catch { return null; }
  }
  function post(resultado) {
    const r = resultado?.tweet || resultado;
    if (!r || /Tombstone|Unavailable|Deleted/.test(r.__typename || '')) return null;
    const legacy = r.legacy;
    const id = r.rest_id || legacy?.id_str;
    const user = r.core?.user_results?.result;
    const usuario = user?.core?.screen_name || user?.legacy?.screen_name;
    if (!legacy || !/^\d+$/.test(id || '') || !usuario) throw new Error('Um post veio em um formato desconhecido. A importação foi pausada sem avançar o lote.');
    const media = legacy.extended_entities?.media || legacy.entities?.media || [];
    const publicado = new Date(legacy.created_at);
    return {
      url: `https://x.com/${usuario}/status/${id}`,
      titulo: '',
      texto: r.note_tweet?.note_tweet_results?.result?.text || legacy.full_text || '(post sem texto)',
      autor: `${user.core?.name || user.legacy?.name || usuario} (@${usuario})`,
      imagem: media[0]?.media_url_https || '',
      publicado_em: Number.isNaN(publicado.getTime()) ? '' : publicado.toISOString(),
    };
  }
  function pagina(body, atual = null) {
    if (body?.errors?.length) throw new Error('O X recusou a leitura dos itens salvos. Abra o X para conferir sua sessão e tente retomar.');
    const raiz = body?.data;
    const candidato = raiz && Object.entries(raiz).find(([key]) => /bookmark/i.test(key))?.[1];
    const instrucoes = candidato?.timeline?.instructions || candidato?.instructions;
    if (!Array.isArray(instrucoes)) throw new Error('A resposta do X mudou. Nenhum progresso deste lote foi descartado.');
    const itens = new Map();
    let cursor;
    let terminou = false;
    let entries = 0;
    const visitar = content => {
      if (!content) return;
      if (content.cursorType === 'Bottom') cursor = content.value;
      const resultado = content.itemContent?.tweet_results?.result || content.tweet_results?.result;
      if (resultado) {
        const item = post(resultado);
        if (item) itens.set(idPost(item.url), item);
      } else if (content.itemContent?.itemType === 'TimelineTweet') {
        throw new Error('O X enviou um post incompleto. Tente retomar a importação.');
      }
      for (const child of content.items || []) visitar(child.item || child);
    };
    for (const inst of instrucoes) {
      if (inst.type === 'TimelineTerminateTimeline' && inst.direction === 'Bottom') terminou = true;
      for (const entry of inst.entries || (inst.entry ? [inst.entry] : [])) { entries++; visitar(entry.content); }
      for (const child of inst.moduleItems || []) { entries++; visitar(child.item || child); }
    }
    // Só um fim explícito encerra: ausência de cursor e lotes vazios são ambíguos.
    if (cursor === '') terminou = true;
    if (!terminou && (typeof cursor !== 'string' || !cursor || cursor === atual)) {
      throw new Error(entries ? 'O X não avançou a lista. Retome mais tarde; o fim não foi confirmado.' : 'O X devolveu um lote vazio sem confirmar o fim. Tente retomar mais tarde.');
    }
    return { itens: [...itens.values()], cursor: terminou ? null : cursor, terminou };
  }
  globalThis.AcervoX = { requisicao, endereco, idPost, pagina };
})();
