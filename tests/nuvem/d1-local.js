// Imita a parte do D1 que o serviço usa, sobre o SQLite do Bun e com as migrações reais.
import { Database } from 'bun:sqlite';
import { readFileSync, readdirSync } from 'node:fs';
import { timingSafeEqual } from 'node:crypto';

// Extensão do Cloudflare que o Bun não tem.
crypto.subtle.timingSafeEqual ??= (a, b) => timingSafeEqual(a, b);

export function criarD1() {
  const pasta = new URL('../../nuvem/migrations/', import.meta.url);
  const db = new Database(':memory:');
  db.exec('PRAGMA foreign_keys = ON');
  for (const f of readdirSync(pasta).sort()) db.exec(readFileSync(new URL(f, pasta), 'utf8'));
  const preparar = (sql, args = []) => ({
    bind: (...novos) => {
      if (novos.length > 100) throw new Error('D1: mais de 100 parâmetros');
      if (novos.some((v) => v === undefined)) throw new Error('D1: parâmetro undefined');
      return preparar(sql, novos);
    },
    all: async () => ({ results: db.query(sql).all(...args) }),
    first: async () => db.query(sql).get(...args) ?? null,
    run: async () => { db.query(sql).run(...args); return { success: true }; },
  });
  return {
    db,
    prepare: (sql) => preparar(sql),
    batch: async (comandos) => {
      db.exec('BEGIN');
      try {
        const r = [];
        for (const c of comandos) r.push(await c.all());
        db.exec('COMMIT');
        return r;
      } catch (e) { db.exec('ROLLBACK'); throw e; }
    },
  };
}
