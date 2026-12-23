import { useCallback, useEffect, useState } from "react";

import { commands, useAppEvent, type Settings } from "@/shared/api";

/** Настройки живут в программе. Здесь только их снимок, свежий после каждого действия. */
export function useSettings() {
  const [settings, setSettings] = useState<Settings | null>(null);
  const [fault, setFault] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const refresh = useCallback(() => void commands.settings().then(setSettings), []);
  useEffect(refresh, [refresh]);
  useAppEvent("phone-added", refresh);
  useAppEvent("relay-changed", refresh);

  const run = async (action: () => Promise<void>) => {
    setBusy(true);
    setFault(null);
    try {
      await action();
    } catch (reason) {
      setFault(String(reason));
    } finally {
      setBusy(false);
      refresh();
    }
  };

  return { settings, fault, busy, run };
}
