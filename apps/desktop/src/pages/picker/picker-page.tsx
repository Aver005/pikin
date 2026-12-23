import { useSelection } from "./use-selection";

export function PickerPage() {
  const { rect, handlers } = useSelection();

  return (
    <main
      {...handlers}
      data-idle={rect === null}
      className="relative h-full cursor-crosshair overflow-hidden data-[idle=true]:bg-ground/60"
    >
      {rect ? (
        // Тень вокруг рамки затемняет всё, кроме выбранного места.
        <div
          className="absolute rounded-2xl shadow-[0_0_0_9999px] ring-2 shadow-ground/60 ring-amber"
          style={{ left: rect.x, top: rect.y, width: rect.width, height: rect.height }}
        />
      ) : (
        <div className="grid h-full place-content-center text-center">
          <p className="text-2xl font-semibold tracking-tight">Обведи место для доски</p>
          <p className="mt-1.5 text-ink/80">Фото будут появляться здесь. Esc — оставить как было</p>
        </div>
      )}
    </main>
  );
}
