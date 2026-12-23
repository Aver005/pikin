import "@/app/styles/index.css";

import { getCurrentWindow } from "@tauri-apps/api/window";
import type { ComponentType } from "react";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";

import { BoardPage } from "@/pages/board";
import { PairPage } from "@/pages/pair";
import { PickerPage } from "@/pages/picker";
import { SettingsPage } from "@/pages/settings";

const PAGES: Record<string, ComponentType> = {
  board: BoardPage,
  pair: PairPage,
  picker: PickerPage,
  settings: SettingsPage,
};

// Листы выбора места пронумерованы по мониторам: picker-0, picker-1.
const [name = ""] = getCurrentWindow().label.split("-");
const Page = PAGES[name];
const root = document.getElementById("root");
if (!Page || !root) throw new Error(`Нет экрана для окна «${name}»`);

createRoot(root).render(
  <StrictMode>
    <Page />
  </StrictMode>,
);
