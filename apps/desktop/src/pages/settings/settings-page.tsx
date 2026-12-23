import { commands } from "@/shared/api";

import { FolderSection } from "./folder-section";
import { KeepSection } from "./keep-section";
import { PhonesSection } from "./phones-section";
import { Switch } from "./switch";
import { useSettings } from "./use-settings";

export function SettingsPage() {
  const { settings, fault, busy, run } = useSettings();
  if (!settings) return <main className="h-full bg-ground" />;

  return (
    <main className="h-full space-y-8 overflow-y-auto bg-ground p-7 [scrollbar-width:none]">
      <FolderSection
        settings={settings}
        busy={busy}
        fault={fault}
        onChoose={() => run(commands.chooseFolder)}
        onGather={() => run(commands.gatherFiles)}
      />
      <KeepSection
        keepDays={settings.keepDays}
        due={settings.due}
        onChange={(days) => run(() => commands.setKeepDays(days))}
      />
      <PhonesSection
        phones={settings.phones}
        onAdd={() => run(commands.pairPhone)}
        onForget={(id) => run(() => commands.forgetPhone(id))}
      />
      <Switch
        label="Запускать вместе с Windows"
        checked={settings.autostart}
        onChange={(on) => run(() => commands.setAutostart(on))}
      />
    </main>
  );
}
