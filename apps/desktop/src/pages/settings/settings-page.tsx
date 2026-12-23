import { commands } from "@/shared/api";

import { FolderSection } from "./folder-section";
import { HotkeySection } from "./hotkey-section";
import { KeepSection } from "./keep-section";
import { NameSection } from "./name-section";
import { PhonesSection } from "./phones-section";
import { RelaySection } from "./relay-section";
import { Switch } from "./switch";
import { useSettings } from "./use-settings";

export function SettingsPage() {
  const { settings, fault, busy, run } = useSettings();
  if (!settings) return <main className="h-full bg-ground" />;

  return (
    <main className="h-full space-y-8 overflow-y-auto bg-ground p-7 [scrollbar-width:none]">
      {fault && <p className="text-sm text-amber">Не получилось: {fault}</p>}
      <NameSection
        key={settings.name}
        name={settings.name}
        onChange={(name) => run(() => commands.setName(name))}
      />
      <FolderSection
        settings={settings}
        busy={busy}
        onChoose={() => run(commands.chooseFolder)}
        onGather={() => run(commands.gatherFiles)}
      />
      <KeepSection
        keepDays={settings.keepDays}
        due={settings.due}
        onChange={(days) => run(() => commands.setKeepDays(days))}
      />
      <HotkeySection
        hotkey={settings.hotkey}
        onChange={(keys) => run(() => commands.setHotkey(keys))}
      />
      <PhonesSection
        phones={settings.phones}
        onAdd={() => run(commands.pairPhone)}
        onForget={(id) => run(() => commands.forgetPhone(id))}
      />
      <RelaySection
        relay={settings.relay}
        busy={busy}
        onChange={(relay) => run(() => commands.setRelay(relay))}
      />
      <Switch
        label="Запускать вместе с Windows"
        checked={settings.autostart}
        onChange={(on) => run(() => commands.setAutostart(on))}
      />
    </main>
  );
}
