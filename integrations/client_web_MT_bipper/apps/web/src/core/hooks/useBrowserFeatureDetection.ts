import { hasWebBluetoothApi } from "@core/browser/webBluetoothSupport.ts";
import { useMemo } from "react";

export type BrowserFeature = "Web Bluetooth" | "Web Serial" | "Secure Context";

interface BrowserSupport {
  supported: BrowserFeature[];
  unsupported: BrowserFeature[];
}

function hasWebSerialApi(): boolean {
  if (typeof navigator === "undefined") {
    return false;
  }
  return (
    "serial" in navigator &&
    !!(navigator as Navigator & { serial?: unknown }).serial
  );
}

export function useBrowserFeatureDetection(): BrowserSupport {
  const support = useMemo(() => {
    const nav = typeof navigator === "undefined" ? undefined : navigator;
    const features: [BrowserFeature, boolean][] = [
      ["Web Bluetooth", hasWebBluetoothApi(nav)],
      ["Web Serial", hasWebSerialApi()],
      // Prefer the browser flag — covers localhost, 127.0.0.1, ::1, and https.
      ["Secure Context", globalThis.isSecureContext === true],
    ];

    return features.reduce<BrowserSupport>(
      (acc, [feature, isSupported]) => {
        const list = isSupported ? acc.supported : acc.unsupported;
        list.push(feature);
        return acc;
      },
      { supported: [], unsupported: [] },
    );
  }, []);

  return support;
}
