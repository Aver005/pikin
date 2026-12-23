import { listen } from "@tauri-apps/api/event";
import { useEffect, useEffectEvent } from "react";

export interface Outgoing {
  stage: "flying" | "landed" | "stored";
  phone: string;
  count: number;
}

interface AppEvents {
  "board-changed": null;
  "board-hover": boolean;
  "board-peek": boolean;
  "in-clipboard": string;
  outgoing: Outgoing;
  "outgoing-failed": string;
  "phone-added": null;
  "relay-changed": null;
}

export function useAppEvent<Name extends keyof AppEvents>(
  name: Name,
  handler: (payload: AppEvents[Name]) => void,
) {
  const onEvent = useEffectEvent(handler);
  useEffect(() => {
    const stop = listen<AppEvents[Name]>(name, (event) => onEvent(event.payload));
    return () => void stop.then((unlisten) => unlisten());
  }, [name]);
}
