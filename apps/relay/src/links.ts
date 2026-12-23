import type { Database } from "bun:sqlite";

import { Fault } from "@/fault";

/** Чья сторона связки: каждая видит только посылки, адресованные ей. */
export type Side = "pc" | "phone";

export interface Party {
  link: string;
  side: Side;
}

export const peerOf = (side: Side): Side => (side === "pc" ? "phone" : "pc");

export const hash = (value: string) =>
  new Bun.CryptoHasher("sha256").update(value).digest("base64url");

interface Row {
  pc_hash: string;
  phone_hash: string;
  push_token: string | null;
}

/** Связка комп — телефон. Ключи сторон храним хешами, ключа шифрования сервер не знает вовсе. */
export class Links {
  constructor(private readonly db: Database) {
    db.run(`CREATE TABLE IF NOT EXISTS link (
      id TEXT PRIMARY KEY, pc_hash TEXT NOT NULL, phone_hash TEXT NOT NULL, push_token TEXT, created_at INTEGER NOT NULL
    ) STRICT`);
  }

  /** Повторная запись с теми же ключами безвредна, чужую связку перезаписать нельзя. */
  register(id: string, pcHash: string, phoneHash: string) {
    const old = this.find(id);
    if (old && (old.pc_hash !== pcHash || old.phone_hash !== phoneHash))
      throw new Fault(409, "link_taken");
    this.db.run(
      "INSERT INTO link (id, pc_hash, phone_hash, created_at) VALUES (?, ?, ?, ?) ON CONFLICT (id) DO NOTHING",
      [id, pcHash, phoneHash, Date.now()],
    );
  }

  enter(id: string, token: string | null): Party {
    const row = this.find(id);
    const given = token ? hash(token) : "";
    if (row?.pc_hash === given) return { link: id, side: "pc" };
    if (row?.phone_hash === given) return { link: id, side: "phone" };
    throw new Fault(401, "stranger");
  }

  remove(id: string) {
    this.db.run("DELETE FROM link WHERE id = ?", [id]);
  }

  pushToken(id: string) {
    return this.find(id)?.push_token ?? null;
  }

  setPushToken(id: string, token: string | null) {
    this.db.run("UPDATE link SET push_token = ? WHERE id = ?", [token, id]);
  }

  private find(id: string) {
    return this.db
      .query<Row, [string]>("SELECT pc_hash, phone_hash, push_token FROM link WHERE id = ?")
      .get(id);
  }
}
