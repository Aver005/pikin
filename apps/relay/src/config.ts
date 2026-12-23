import { z } from "zod";

const MB = 1_000_000;
const optional = z
  .string()
  .optional()
  .transform((value) => value || undefined);

const schema = z.object({
  ACCESS_KEY: z.string().min(32, "ACCESS_KEY короче 32 знаков"),
  PORT: z.coerce.number().int().default(3000),
  DATA_DIR: z.string().default("./data"),
  FIREBASE_KEY_FILE: optional,
  KEEP_DAYS: z.coerce.number().positive().default(7),
  MAX_PARCEL_MB: z.coerce.number().positive().default(4096),
  MAX_LINK_MB: z.coerce.number().positive().default(10_240),
});

export type Config = ReturnType<typeof readConfig>;

/** Проверяем всё на старте: половинчатая настройка должна ронять запуск, а не первую посылку. */
export function readConfig(env: Record<string, string | undefined>) {
  const raw = schema.parse(env);
  return {
    accessKey: raw.ACCESS_KEY,
    port: raw.PORT,
    dataDir: raw.DATA_DIR,
    firebaseKeyFile: raw.FIREBASE_KEY_FILE,
    keepMs: raw.KEEP_DAYS * 24 * 60 * 60 * 1000,
    maxParcel: raw.MAX_PARCEL_MB * MB,
    maxLink: raw.MAX_LINK_MB * MB,
  };
}
