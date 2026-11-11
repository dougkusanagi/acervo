import { test, expect } from 'bun:test';
import '../../extension/x-api.js';
const { AcervoX: X } = globalThis;
const request = (vars = {}) => `https://x.com/i/api/graphql/real-query-id/Bookmarks?variables=${encodeURIComponent(JSON.stringify({count:20,...vars}))}&features=%7B%22test%22%3Atrue%7D`;
export const tweet = (id = '100', user = 'autor') => ({
  __typename: 'Tweet', rest_id: id,
  core: { user_results: { result: { core: { screen_name: user, name: 'Uma pessoa' } } } },
  legacy: { full_text: 'Uma cena de anime 日本語', created_at: 'Wed Nov 11 10:00:00 +0000 2026',
    extended_entities: { media: [{ media_url_https: 'https://pbs.twimg.com/media/test.jpg' }] } },
});
export const response = (tweets = [tweet()], cursor = 'next') => ({ data: { bookmark_timeline_v2: { timeline: { instructions: [
  { type: 'TimelineAddEntries', entries: [
    ...tweets.map(t => ({ content: { itemContent: { tweet_results: { result: t } } } })),
    ...(cursor === undefined ? [] : [{ content: { cursorType: 'Bottom', value: cursor } }]),
  ] },
] } } } });

test('aceita só leitura de bookmarks sem pesquisa nem pasta; preserva features e altera cursor', () => {
  expect(X.requisicao(request())).not.toBeNull();
  for (const u of [request().replace('x.com', 'evil.test'), request().replace('/Bookmarks?', '/Likes?'), request({folderId:'1'}), request({query:'palavra'}), request().replace('graphql/', 'graphql/a/')]) expect(X.requisicao(u)).toBeNull();
  const u = new URL(X.endereco(request({cursor:'antigo'}), 'novo'));
  expect(JSON.parse(u.searchParams.get('variables'))).toEqual({count:20,cursor:'novo'});
  expect(JSON.parse(u.searchParams.get('features'))).toEqual({test:true});
  expect(JSON.parse(new URL(X.endereco(request({cursor:'antigo'}), null)).searchParams.get('variables')).cursor).toBeUndefined();
});

test('extrai conteúdo sem confundir citação com post salvo, preserva nota e mídia', () => {
  const t = tweet();
  t.quoted_status_result = { result: tweet('999') };
  t.note_tweet = {note_tweet_results:{result:{text:'Texto longo completo'}}};
  const p = X.pagina(response([{__typename:'TweetWithVisibilityResults',tweet:t}]));
  expect(p.itens).toHaveLength(1);
  expect(p.itens[0]).toEqual({url:'https://x.com/autor/status/100',titulo:'',texto:'Texto longo completo',autor:'Uma pessoa (@autor)',imagem:'https://pbs.twimg.com/media/test.jpg',publicado_em:'2026-11-11T10:00:00.000Z'});
  expect(p.cursor).toBe('next');
  expect(p.terminou).toBe(false);
});

test('usuário legacy, módulos, duplicados e posts indisponíveis', () => {
  const t = tweet(); t.core.user_results.result = { legacy: {screen_name:'antigo', name:'Nome'} };
  const body = response([]);
  body.data.bookmark_timeline_v2.timeline.instructions[0].entries.unshift({content:{items:[{item:{itemContent:{tweet_results:{result:t}}}},{item:{itemContent:{tweet_results:{result:t}}}}]}});
  expect(X.pagina(body).itens).toHaveLength(1);
  expect(X.pagina(body).itens[0].autor).toBe('Nome (@antigo)');
  expect(X.pagina(response([{__typename:'TweetTombstone'}])).itens).toHaveLength(0);
});

test('fim explícito é exigido; erros, cursor repetido e formatos desconhecidos pausam', () => {
  expect(X.pagina(response([], '')).terminou).toBe(true);
  const body = response([]);
  body.data.bookmark_timeline_v2.timeline.instructions = [{type:'TimelineTerminateTimeline',direction:'Bottom'}];
  expect(X.pagina(body).terminou).toBe(true);
  for (const body of [{errors:[{message:'private'}]}, {}, response([{}]), response([], null)]) expect(()=>X.pagina(body)).toThrow();
  expect(()=>X.pagina(response([], 'same'), 'same')).toThrow();
});

test('identifica posts por ID mesmo após troca do nome do perfil', () => {
  expect(X.idPost('https://x.com/novo/status/123/photo/1')).toBe(X.idPost('https://twitter.com/antigo/status/123'));
  expect(X.idPost('https://evil.test/a/status/123')).toBeNull();
});
