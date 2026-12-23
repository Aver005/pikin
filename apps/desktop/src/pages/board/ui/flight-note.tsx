import { CheckIcon, SmartphoneIcon, TriangleAlertIcon } from "lucide-react";

import type { Flight } from "../lib/use-outgoing";

const ICONS = { flying: SmartphoneIcon, done: CheckIcon, failed: TriangleAlertIcon };

export function FlightNote({ flight }: { flight: Flight }) {
  const Icon = ICONS[flight.tone];
  return (
    <p
      role="status"
      data-tone={flight.tone}
      className="absolute inset-x-2 bottom-2 z-10 flex h-10 animate-land items-center gap-2.5 rounded-xl bg-amber px-3.5 text-[13px] font-semibold text-on-amber shadow-lg shadow-black/40 data-[tone=done]:bg-done data-[tone=failed]:bg-raised data-[tone=failed]:text-ink"
    >
      <Icon
        data-moving={flight.tone === "flying"}
        className="size-4 shrink-0 data-[moving=true]:animate-pulse"
      />
      <span className="truncate">{flight.text}</span>
    </p>
  );
}
