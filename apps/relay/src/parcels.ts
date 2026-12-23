import type { Database } from "bun:sqlite";
import { mkdir, open, rm } from "node:fs/promises";
import { join } from "node:path";

import { Fault } from "@/fault";
import { peerOf, type Party, type Side } from "@/links";

const DAY_MS = 24 * 60 * 60 * 1000;

interface Row {
  id: string;
  link: string;
  recipient: Side;
  size: number;
  received: number;
  meta: string;
  created_at: number;
}

export interface Limits {
  parcel: number;
  link: number;
}

/** Зашифрованные посылки на диске. Что внутри и как называется, сервер не знает. */
export class Parcels {
  private readonly busy = new Set<string>();

  constructor(
    private readonly db: Database,
    private readonly dir: string,
    private readonly limits: Limits,
  ) {
    db.run(`CREATE TABLE IF NOT EXISTS parcel (
      link TEXT NOT NULL, id TEXT NOT NULL, recipient TEXT NOT NULL, size INTEGER NOT NULL, received INTEGER NOT NULL DEFAULT 0,
      meta TEXT NOT NULL, created_at INTEGER NOT NULL, PRIMARY KEY (link, id)
    ) STRICT`);
  }

  inbox({ link, side }: Party) {
    return this.db
      .query<Pick<Row, "id" | "size" | "meta">, [string, Side]>(
        "SELECT id, size, meta FROM parcel WHERE link = ? AND recipient = ? AND received = size ORDER BY created_at",
      )
      .all(link, side);
  }

  /** `null` — такой посылки нет: ещё не начинали или адресат её уже забрал. */
  progress({ link }: Party, id: string) {
    const row = this.find(link, id);
    return row ? { received: row.received, done: row.received === row.size } : null;
  }

  async append(
    { link, side }: Party,
    id: string,
    about: { size: number; meta: string; offset: number },
    body: ReadableStream<Uint8Array> | null,
  ) {
    return this.alone(link, id, async () => {
      const row = this.find(link, id) ?? this.begin(link, id, peerOf(side), about);
      if (row.recipient === side) throw new Fault(409, "not_yours");
      if (row.size !== about.size) throw new Fault(400, "wrong_size");
      if (row.received !== about.offset)
        throw new Fault(409, "wrong_offset", { received: row.received });
      const received = await this.write(row, body);
      return { received, done: received === row.size };
    });
  }

  /** Одну посылку трогает кто-то один: иначе удаление стёрло бы файл, который уже пишут заново. */
  private async alone<T>(link: string, id: string, work: () => Promise<T>): Promise<T> {
    const lock = `${link}/${id}`;
    if (this.busy.has(lock)) throw new Fault(409, "busy");
    this.busy.add(lock);
    try {
      return await work();
    } finally {
      this.busy.delete(lock);
    }
  }

  file({ link, side }: Party, id: string) {
    const row = this.find(link, id);
    if (!row || row.recipient !== side || row.received !== row.size)
      throw new Fault(404, "no_parcel");
    return Bun.file(this.path(link, id));
  }

  /** Забрать может адресат, передумать — отправитель. Поэтому сторону не проверяем. */
  async remove({ link }: Pick<Party, "link">, id: string) {
    await this.alone(link, id, async () => {
      this.db.run("DELETE FROM parcel WHERE link = ? AND id = ?", [link, id]);
      await rm(this.path(link, id), { force: true });
    });
  }

  async removeLink(link: string) {
    this.db.run("DELETE FROM parcel WHERE link = ?", [link]);
    await rm(join(this.dir, link), { recursive: true, force: true });
  }

  /** Не дождались адресата или отправитель бросил на полпути. */
  async sweep(keepMs: number, now = Date.now()) {
    const old = this.db
      .query<Pick<Row, "link" | "id">, [number, number]>(
        "SELECT link, id FROM parcel WHERE created_at < ? OR (received < size AND created_at < ?)",
      )
      .all(now - keepMs, now - DAY_MS);
    for (const { link, id } of old) {
      if (!this.busy.has(`${link}/${id}`)) await this.remove({ link }, id);
    }
    return old.length;
  }

  private begin(
    link: string,
    id: string,
    recipient: Side,
    { size, meta }: { size: number; meta: string },
  ): Row {
    if (size > this.limits.parcel) throw new Fault(413, "too_big");
    const used = this.db
      .query<{ total: number | null }, [string]>(
        "SELECT sum(size) AS total FROM parcel WHERE link = ?",
      )
      .get(link)?.total;
    if ((used ?? 0) + size > this.limits.link) throw new Fault(507, "full");
    const row: Row = { link, id, recipient, size, received: 0, meta, created_at: Date.now() };
    this.db.run(
      "INSERT INTO parcel (link, id, recipient, size, meta, created_at) VALUES (?, ?, ?, ?, ?, ?)",
      [link, id, recipient, size, meta, row.created_at],
    );
    return row;
  }

  private async write(row: Row, body: ReadableStream<Uint8Array> | null) {
    await mkdir(join(this.dir, row.link), { recursive: true });
    let received = row.received;
    const file = await open(this.path(row.link, row.id), received === 0 ? "w" : "r+");
    try {
      for await (const chunk of body ?? []) {
        if (received + chunk.length > row.size) throw new Fault(400, "wrong_size");
        // Диск может принять не всё сразу. Счёт ведём по записанному, иначе в файле останется дыра.
        for (let at = 0; at < chunk.length;) {
          const { bytesWritten } = await file.write(chunk, at, chunk.length - at, received);
          at += bytesWritten;
          received += bytesWritten;
        }
      }
    } finally {
      // Счёт в базе обновляем и после обрыва: с этого места отправитель продолжит.
      await file.sync();
      await file.close();
      this.db.run("UPDATE parcel SET received = ? WHERE link = ? AND id = ?", [
        received,
        row.link,
        row.id,
      ]);
    }
    return received;
  }

  private find(link: string, id: string) {
    return this.db
      .query<Row, [string, string]>("SELECT * FROM parcel WHERE link = ? AND id = ?")
      .get(link, id);
  }

  private path(link: string, id: string) {
    return join(this.dir, link, id);
  }
}
