import { useEffect, useState } from "react";

import { commands, useAppEvent } from "@/shared/api";

type Invite =
  | { step: "loading" }
  | { step: "ready"; qr: string }
  | { step: "failed"; reason: string }
  | { step: "paired" };

// Код живёт пять минут, меняем чуть раньше, чтобы на экране не висел мёртвый.
const REFRESH_MS = 4.5 * 60 * 1000;

export function useInvite(): Invite {
  const [invite, setInvite] = useState<Invite>({ step: "loading" });
  const paired = invite.step === "paired";

  useEffect(() => {
    if (paired) return;
    const load = () =>
      void commands.invite().then(
        ({ qr }) => setInvite({ step: "ready", qr }),
        (reason: unknown) => setInvite({ step: "failed", reason: String(reason) }),
      );
    load();
    const timer = setInterval(load, REFRESH_MS);
    return () => clearInterval(timer);
  }, [paired]);
  useAppEvent("phone-added", () => setInvite({ step: "paired" }));

  return invite;
}
