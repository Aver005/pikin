import { Database } from "bun:sqlite";
import { mkdirSync } from "node:fs";
import { join } from "node:path";

import { z } from "zod";

import type { Config } from "@/config";
import { Fault } from "@/fault";
import { hash, Links, peerOf, type Party } from "@/links";
import { Live } from "@/live";
import { Parcels } from "@/parcels";
import type { Push } from "@/push";

const ID = /^[A-Za-z0-9_-]{8,64}$/;
const digest = z.string().regex(/^[A-Za-z0-9_-]{43}$/);
const registration = z.object({ pc: digest, phone: digest });
const pushAddress = z.object({ token: z.string().min(1).max(4096).nullable() });
const about = z.object({
  size: z.coerce.number().int().positive(),
  offset: z.coerce.number().int().nonnegative().default(0),
  meta: z.string().min(1).max(8192),
});
const MAX_JSON = 16_384;
const WAKE_PAUSE_MS = 1500;

type Request_ = Bun.BunRequest<string>;
type Handler = (request: Request_, party: Party) => Response | Promise<Response>;

export function createServer(config: Config, push: Push | null) {
  mkdirSync(config.dataDir, { recursive: true });
  const db = new Database(join(config.dataDir, "relay.sqlite"), { create: true, strict: true });
  db.run("PRAGMA journal_mode = WAL");
  const links = new Links(db);
  const parcels = new Parcels(db, join(config.dataDir, "parcels"), {
    parcel: config.maxParcel,
    link: config.maxLink,
  });
  const live = new Live();
  const accessHash = hash(config.accessKey);
  const wokenAt = new Map<string, number>();

  const wake = async (link: string) => {
    const token = links.pushToken(link);
    const recently = Date.now() - (wokenAt.get(link) ?? 0) < WAKE_PAUSE_MS;
    if (!push || !token) return false;
    // Пачка фото — один звонок: телефон всё равно заберёт всё сразу.
    if (recently) return true;
    wokenAt.set(link, Date.now());
    const result = await push(token).catch((error: unknown) => {
      console.error("пуш не ушёл:", error);
      return "failed" as const;
    });
    if (result === "gone") links.setPushToken(link, null);
    return result === "sent";
  };

  /** Пускает только сторону связки. Одна проверка на все маршруты, забыть её негде. */
  const inside =
    (handler: Handler) =>
    async (request: Request_): Promise<Response> => {
      const link = id(request, "link");
      const token = request.headers.get("authorization")?.replace(/^Bearer /, "") ?? null;
      return handler(request, links.enter(link, token));
    };

  const server = Bun.serve({
    port: config.port,
    // Предел самой посылки проверяем раньше, по заявленному размеру.
    maxRequestBodySize: config.maxParcel,
    idleTimeout: 60,
    routes: {
      "/healthz": new Response("ok"),
      "/v1/links/:link": {
        PUT: async (request) => {
          if (hash(request.headers.get("x-access-key") ?? "") !== accessHash)
            throw new Fault(401, "stranger");
          const { pc, phone } = registration.parse(await json(request));
          links.register(id(request, "link"), pc, phone);
          return Response.json({ ok: true });
        },
        GET: inside((_, party) => {
          const peer = { link: party.link, side: peerOf(party.side) };
          return Response.json({
            peerOnline: live.isOnline(peer),
            waiting: parcels.inbox(party).length,
          });
        }),
        DELETE: inside(async (_, { link, side }) => {
          if (side !== "pc") throw new Fault(403, "pc_only");
          links.remove(link);
          live.close(link);
          await parcels.removeLink(link);
          return Response.json({ ok: true });
        }),
      },
      "/v1/links/:link/events": {
        GET: inside((request, party) => {
          server.timeout(request, 0);
          return new Response(live.open(party, request.signal), {
            headers: {
              "content-type": "text/event-stream",
              "cache-control": "no-store",
              "x-accel-buffering": "no",
            },
          });
        }),
      },
      "/v1/links/:link/push": {
        PUT: inside(async (request, { link, side }) => {
          if (side !== "phone") throw new Fault(403, "phone_only");
          links.setPushToken(link, pushAddress.parse(await json(request)).token);
          return Response.json({ ok: true });
        }),
      },
      "/v1/links/:link/wake": {
        POST: inside(async (_, { link, side }) => {
          if (side !== "pc") throw new Fault(403, "pc_only");
          return Response.json({ woken: await wake(link) });
        }),
      },
      "/v1/links/:link/inbox": { GET: inside((_, party) => Response.json(parcels.inbox(party))) },
      "/v1/links/:link/parcels/:id": {
        HEAD: inside((request, party) => {
          const progress = parcels.progress(party, id(request, "id"));
          if (!progress) return new Response(null, { status: 404 });
          return new Response(null, { headers: { "x-received": String(progress.received) } });
        }),
        GET: inside((request, party) => {
          const file = parcels.file(party, id(request, "id"));
          const offset = z.coerce
            .number()
            .int()
            .nonnegative()
            .parse(query(request, "offset") ?? 0);
          server.timeout(request, 0);
          return new Response(file.slice(Math.min(offset, file.size)), {
            headers: { "content-type": "application/octet-stream", "cache-control": "no-store" },
          });
        }),
        PUT: inside(async (request, party) => {
          const parcel = about.parse({
            size: request.headers.get("x-size"),
            meta: request.headers.get("x-meta"),
            offset: query(request, "offset") ?? 0,
          });
          const progress = await parcels.append(party, id(request, "id"), parcel, request.body);
          if (progress.done) {
            const peer = { link: party.link, side: peerOf(party.side) };
            live.notify(peer);
            if (peer.side === "phone" && !live.isOnline(peer)) void wake(party.link);
          }
          return Response.json(progress);
        }),
        DELETE: inside(async (request, party) => {
          await parcels.remove(party, id(request, "id"));
          return Response.json({ ok: true });
        }),
      },
    },
    fetch: () => new Response("нет такого адреса", { status: 404 }),
    error: explain,
  });

  return { server, sweep: () => parcels.sweep(config.keepMs) };
}

function id(request: Request_, name: "link" | "id"): string {
  const value = (request.params as Record<string, string>)[name] ?? "";
  if (!ID.test(value)) throw new Fault(400, "bad_id");
  return value;
}

const query = (request: Request, name: string) => new URL(request.url).searchParams.get(name);

async function json(request: Request): Promise<unknown> {
  if (Number(request.headers.get("content-length") ?? Infinity) > MAX_JSON)
    throw new Fault(413, "too_big");
  return request.json();
}

function explain(error: unknown): Response {
  if (error instanceof Fault)
    return Response.json({ error: error.code, ...error.details }, { status: error.status });
  if (error instanceof z.ZodError || error instanceof SyntaxError)
    return Response.json({ error: "bad_request" }, { status: 400 });
  console.error(error);
  return Response.json({ error: "internal" }, { status: 500 });
}
