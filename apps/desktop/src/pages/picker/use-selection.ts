import { useEffect, useState, type PointerEvent } from "react";

import { commands, type Rect } from "@/shared/api";

interface Point {
  x: number;
  y: number;
}

const between = (a: Point, b: Point): Rect => ({
  x: Math.min(a.x, b.x),
  y: Math.min(a.y, b.y),
  width: Math.abs(a.x - b.x),
  height: Math.abs(a.y - b.y),
});

const toPhysical = (rect: Rect): Rect => {
  const scale = window.devicePixelRatio;
  return {
    x: Math.round(rect.x * scale),
    y: Math.round(rect.y * scale),
    width: Math.round(rect.width * scale),
    height: Math.round(rect.height * scale),
  };
};

const pointOf = (event: PointerEvent): Point => ({ x: event.clientX, y: event.clientY });
// Случайный щелчок не должен превращать доску в точку.
const MIN_DRAG = 24;

export function useSelection() {
  const [start, setStart] = useState<Point | null>(null);
  const [end, setEnd] = useState<Point | null>(null);
  const rect = start && end ? between(start, end) : null;

  useEffect(() => {
    const cancel = (event: KeyboardEvent) => {
      if (event.key === "Escape") void commands.cancelPicker();
    };
    addEventListener("keydown", cancel);
    return () => removeEventListener("keydown", cancel);
  }, []);

  const handlers = {
    onPointerDown: (event: PointerEvent) => {
      event.currentTarget.setPointerCapture(event.pointerId);
      setStart(pointOf(event));
      setEnd(pointOf(event));
    },
    onPointerMove: (event: PointerEvent) => {
      if (start) setEnd(pointOf(event));
    },
    onPointerUp: () => {
      setStart(null);
      if (rect && rect.width > MIN_DRAG && rect.height > MIN_DRAG) {
        void commands.placeBoard(toPhysical(rect));
      }
    },
  };
  return { rect, handlers };
}
