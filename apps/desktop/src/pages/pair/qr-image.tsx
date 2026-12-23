import { useMemo } from "react";

interface QrImageProps {
  svg: string;
}

/** Картинкой, а не разметкой: так чужой SVG не выполнит ни строчки. */
export function QrImage({ svg }: QrImageProps) {
  const src = useMemo(
    () => `data:image/svg+xml,${encodeURIComponent(svg.replaceAll("currentColor", "#17141c"))}`,
    [svg],
  );
  return (
    <div className="w-full rounded-2xl bg-ink p-5">
      <img src={src} alt="QR-код для подключения телефона" className="aspect-square w-full" />
    </div>
  );
}
