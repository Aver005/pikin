import { z } from "zod";

const accountSchema = z.object({
  project_id: z.string(),
  client_email: z.string(),
  private_key: z.string(),
  token_uri: z.url(),
});
type Account = z.infer<typeof accountSchema>;

const SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
const HOUR = 3600;

export type PushResult = "sent" | "gone" | "failed";
export type Push = (deviceToken: string) => Promise<PushResult>;

/** Будит телефон. В сигнале нет ничего, кроме «проснись»: Google не узнаёт ни имён, ни текста. */
export async function firebasePush(keyFile: string): Promise<Push> {
  const account = accountSchema.parse(await Bun.file(keyFile).json());
  let access = { token: "", until: 0 };

  return async (deviceToken) => {
    if (access.until < Date.now()) access = await logIn(account);
    const answer = await fetch(
      `https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`,
      {
        method: "POST",
        headers: { authorization: `Bearer ${access.token}`, "content-type": "application/json" },
        body: JSON.stringify({
          message: {
            token: deviceToken,
            data: { wake: "1" },
            android: { priority: "HIGH", ttl: "86400s", collapse_key: "wake" },
          },
        }),
        signal: AbortSignal.timeout(10_000),
      },
    );
    if (answer.ok) return "sent";
    // Приложение удалили или переставили: этот адрес больше не оживёт.
    if (answer.status === 404) return "gone";
    console.error("пуш не ушёл:", answer.status, await answer.text());
    return "failed";
  };
}

async function logIn(account: Account) {
  const now = Math.floor(Date.now() / 1000);
  const claims = {
    iss: account.client_email,
    scope: SCOPE,
    aud: account.token_uri,
    iat: now,
    exp: now + HOUR,
  };
  const unsigned = [{ alg: "RS256", typ: "JWT" }, claims].map(encode).join(".");
  const der = Buffer.from(account.private_key.replace(/-----[^-]+-----|\s/g, ""), "base64");
  const algorithm = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
  const key = await crypto.subtle.importKey("pkcs8", der, algorithm, false, ["sign"]);
  const signature = await crypto.subtle.sign(algorithm, key, Buffer.from(unsigned));
  const answer = await fetch(account.token_uri, {
    method: "POST",
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${unsigned}.${Buffer.from(signature).toString("base64url")}`,
    }),
    signal: AbortSignal.timeout(10_000),
  });
  if (!answer.ok) throw new Error(`Google не пустил: ${answer.status}`);
  const { access_token, expires_in } = z
    .object({ access_token: z.string(), expires_in: z.number() })
    .parse(await answer.json());
  // С запасом в минуту, чтобы ключ не протух в дороге.
  return { token: access_token, until: Date.now() + (expires_in - 60) * 1000 };
}

const encode = (value: unknown) => Buffer.from(JSON.stringify(value)).toString("base64url");
