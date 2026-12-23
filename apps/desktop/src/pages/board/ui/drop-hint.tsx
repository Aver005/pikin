import { SmartphoneIcon } from "lucide-react";

export function DropHint() {
  return (
    <div className="pointer-events-none absolute inset-0 z-20 grid animate-land place-content-center justify-items-center gap-2 rounded-2xl bg-ground/90 ring-2 ring-amber ring-inset">
      <SmartphoneIcon className="size-9 text-amber" strokeWidth={1.6} />
      <p className="font-semibold tracking-tight">Отпусти, и на телефон</p>
    </div>
  );
}
