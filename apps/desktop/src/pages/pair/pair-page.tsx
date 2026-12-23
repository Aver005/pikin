import { getCurrentWindow } from "@tauri-apps/api/window";
import { CheckIcon } from "lucide-react";

import { QrImage } from "./qr-image";
import { useInvite } from "./use-invite";

export function PairPage() {
  const invite = useInvite();

  return (
    <main className="flex h-full flex-col bg-ground p-7">
      {invite.step === "paired" ? (
        <Paired />
      ) : (
        <>
          <h1 className="text-xl font-semibold tracking-tight">Подключи телефон</h1>
          <p className="mt-1.5 text-sm text-dim">
            Открой Pikin на телефоне и наведи на код. Телефон и комп должны быть в одной сети.
          </p>
          <div className="mt-6 grid flex-1 place-items-center">
            {invite.step === "ready" && <QrImage svg={invite.qr} />}
            {invite.step === "failed" && <p className="text-sm text-amber">{invite.reason}</p>}
          </div>
        </>
      )}
    </main>
  );
}

function Paired() {
  return (
    <div className="grid flex-1 place-content-center justify-items-center text-center">
      <span className="grid size-16 animate-land place-items-center rounded-full bg-done text-ground">
        <CheckIcon className="size-8" strokeWidth={3} />
      </span>
      <h1 className="mt-5 text-xl font-semibold tracking-tight">Телефон подключён</h1>
      <p className="mt-1.5 text-sm text-dim">Фото будут прилетать на доску рабочего стола.</p>
      <button
        type="button"
        onClick={() => void getCurrentWindow().close()}
        className="mt-7 h-11 rounded-xl bg-amber px-6 font-semibold text-on-amber"
      >
        Готово
      </button>
    </div>
  );
}
