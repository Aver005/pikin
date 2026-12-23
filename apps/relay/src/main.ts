import { readConfig } from "@/config";
import { firebasePush } from "@/push";
import { createServer } from "@/server";

const HOUR_MS = 60 * 60 * 1000;

const config = readConfig(process.env);
const push = config.firebaseKeyFile ? await firebasePush(config.firebaseKeyFile) : null;
const { server, sweep } = createServer(config, push);

const tidy = () => void sweep().catch((error: unknown) => console.error("уборка:", error));
tidy();
setInterval(tidy, HOUR_MS);
console.log(`Pikin relay на ${server.port}, пуши ${push ? "включены" : "выключены"}`);
