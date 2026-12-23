import { afterEach, beforeEach, expect, test } from "bun:test";
import { existsSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

import { readConfig } from "@/config";
import { hash } from "@/links";
import type { PushResult } from "@/push";
import { createServer } from "@/server";

const LINK = "link-for-tests";
const KEY = "k".repeat(40);
let dir: string;
let relay: ReturnType<typeof createServer>;
let pushes: string[];
let answer: PushResult;

beforeEach(async () => {
  dir = mkdtempSync(join(tmpdir(), "relay-"));
  pushes = [];
  answer = "sent";
  const config = readConfig({
    ACCESS_KEY: KEY,
    DATA_DIR: dir,
    PORT: "0",
    MAX_PARCEL_MB: "0.001",
    MAX_LINK_MB: "0.0015",
  });
  relay = createServer(config, async (token) => {
    pushes.push(token);
    return answer;
  });
  await call(
    "PUT",
    "",
    null,
    { pc: hash("pc-token"), phone: hash("phone-token") },
    { "x-access-key": KEY },
  );
});
afterEach(async () => {
  await relay.server.stop(true);
  try {
    rmSync(dir, { recursive: true, force: true });
  } catch {
    // Windows отпускает файл базы не сразу, временная папка подождёт.
  }
});

const call = (
  method: string,
  path: string,
  token: string | null,
  body?: unknown,
  headers: Record<string, string> = {},
) =>
  fetch(`http://localhost:${relay.server.port}/v1/links/${LINK}${path}`, {
    method,
    headers: { ...(token && { authorization: `Bearer ${token}` }), ...headers },
    ...(body !== undefined && { body: typeof body === "string" ? body : JSON.stringify(body) }),
  });
const put = (token: string, id: string, text: string, size = text.length, offset = 0) =>
  call("PUT", `/parcels/${id}?offset=${offset}`, token, text, {
    "x-size": String(size),
    "x-meta": "sealed",
  });

test("чужие не заходят, чужую связку не перезаписать", async () => {
  expect((await call("GET", "/inbox", null)).status).toBe(401);
  expect((await call("GET", "/inbox", "nope")).status).toBe(401);
  const hijack = { pc: hash("evil"), phone: hash("evil") };
  expect((await call("PUT", "", null, hijack, { "x-access-key": "wrong" })).status).toBe(401);
  expect((await call("PUT", "", null, hijack, { "x-access-key": KEY })).status).toBe(409);
});

test("посылка докачивается, видна только адресату и исчезает, когда забрали", async () => {
  expect(await (await put("phone-token", "parcel-01", "hello", 10)).json()).toEqual({
    received: 5,
    done: false,
  });
  expect(await (await call("GET", "/inbox", "pc-token")).json()).toEqual([]);
  const wrong = await put("phone-token", "parcel-01", "hello", 10);
  expect([wrong.status, await wrong.json()]).toEqual([409, { error: "wrong_offset", received: 5 }]);
  expect((await call("HEAD", "/parcels/parcel-01", "phone-token")).headers.get("x-received")).toBe(
    "5",
  );
  expect(await (await put("phone-token", "parcel-01", "world", 10, 5)).json()).toEqual({
    received: 10,
    done: true,
  });

  expect(await (await call("GET", "/inbox", "phone-token")).json()).toEqual([]);
  expect((await call("GET", "/parcels/parcel-01", "phone-token")).status).toBe(404);
  expect(await (await call("GET", "/inbox", "pc-token")).json()).toEqual([
    { id: "parcel-01", size: 10, meta: "sealed" },
  ]);
  expect(await (await call("GET", "/parcels/parcel-01?offset=5", "pc-token")).text()).toBe("world");
  await call("DELETE", "/parcels/parcel-01", "pc-token");
  expect(await (await call("GET", "/inbox", "pc-token")).json()).toEqual([]);
  expect(existsSync(join(dir, "parcels", LINK, "parcel-01"))).toBe(false);
});

test("лишнее не принимаем", async () => {
  expect((await put("phone-token", "parcel-02", "123456", 3)).status).toBe(400);
  expect((await put("phone-token", "parcel-03", "x", 5000)).status).toBe(413);
  await put("phone-token", "parcel-04", "x", 900);
  expect((await put("phone-token", "parcel-05", "x", 900)).status).toBe(507);
  expect((await put("phone-token", "..%2F..%2Fevil", "x")).status).toBe(400);
});

test("комп узнаёт о посылке по открытому потоку", async () => {
  expect(await (await call("GET", "", "phone-token")).json()).toEqual({
    peerOnline: false,
    waiting: 0,
  });
  const stop = new AbortController();
  const events = await fetch(`http://localhost:${relay.server.port}/v1/links/${LINK}/events`, {
    headers: { authorization: "Bearer pc-token" },
    signal: stop.signal,
  });
  const reader = events.body!.getReader();
  const next = async () => new TextDecoder().decode((await reader.read()).value);
  expect(await next()).toContain("inbox");
  expect(await (await call("GET", "", "phone-token")).json()).toEqual({
    peerOnline: true,
    waiting: 0,
  });
  await put("phone-token", "parcel-06", "hi");
  expect(await next()).toContain("inbox");
  stop.abort();
  await Bun.sleep(50);
  expect(await (await call("GET", "", "phone-token")).json()).toEqual({
    peerOnline: false,
    waiting: 0,
  });
});

test("телефон будим один раз на пачку, мёртвый адрес забываем", async () => {
  await call("PUT", "/push", "phone-token", { token: "device" });
  await put("pc-token", "parcel-07", "a");
  await put("pc-token", "parcel-08", "b");
  await Bun.sleep(30);
  expect(pushes).toEqual(["device"]);
  expect((await call("POST", "/wake", "phone-token")).status).toBe(403);
  await Bun.sleep(1550);
  answer = "gone";
  expect(await (await call("POST", "/wake", "pc-token")).json()).toEqual({ woken: false });
  await Bun.sleep(1550);
  await call("POST", "/wake", "pc-token");
  expect(pushes).toHaveLength(2);
});

test("разорвали связку — не осталось ничего", async () => {
  const events = await call("GET", "/events", "pc-token");
  const reader = events.body!.getReader();
  await reader.read();
  await put("phone-token", "parcel-09", "hi");
  expect((await call("DELETE", "", "phone-token")).status).toBe(403);
  await call("DELETE", "", "pc-token");
  await reader.read();
  expect((await reader.read()).done).toBe(true);
  expect((await call("GET", "/inbox", "pc-token")).status).toBe(401);
  expect(existsSync(join(dir, "parcels", LINK))).toBe(false);
});
