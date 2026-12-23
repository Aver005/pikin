import { listen } from "@tauri-apps/api/event";
import { useEffect, useEffectEvent } from "react";

interface AppEvents {
  "board-changed": null;
  "board-peek": boolean;
  "in-clipboard": string;
  "phone-added": null;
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
