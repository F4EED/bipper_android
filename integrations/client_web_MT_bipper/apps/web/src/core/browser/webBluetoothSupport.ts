/**
 * Web Bluetooth availability.
 *
 * Chrome documents that Linux (and old Windows) hide `navigator.bluetooth`
 * until `chrome://flags/#enable-experimental-web-platform-features` is on.
 * Firefox and Safari never expose the API. A non-secure origin also hides it.
 */

export type WebBluetoothBlockReason =
  | "none"
  | "insecure-context"
  | "unsupported-browser"
  | "linux-experimental-flag"
  | "api-missing";

export interface NavigatorBluetoothProbe {
  bluetooth?: unknown;
  userAgent?: string;
}

export function hasWebBluetoothApi(
  nav: NavigatorBluetoothProbe | undefined,
): boolean {
  if (!nav) {
    return false;
  }
  return "bluetooth" in nav && !!nav.bluetooth;
}

function isChromiumUa(ua: string): boolean {
  return /Chrome\//i.test(ua) || /Chromium\//i.test(ua) || /Edg\//i.test(ua);
}

function isFirefoxUa(ua: string): boolean {
  return /Firefox\//i.test(ua) || /Fennec\//i.test(ua);
}

function isSafariUa(ua: string): boolean {
  return /Safari\//i.test(ua) && !isChromiumUa(ua) && !/Android/i.test(ua);
}

function isDesktopLinuxUa(ua: string): boolean {
  return /Linux/i.test(ua) && !/Android/i.test(ua);
}

export function getWebBluetoothBlockReason(
  nav: NavigatorBluetoothProbe | undefined,
  isSecureContext: boolean,
): WebBluetoothBlockReason {
  if (hasWebBluetoothApi(nav)) {
    return "none";
  }
  if (!isSecureContext) {
    return "insecure-context";
  }
  const ua = nav?.userAgent ?? "";
  if (isFirefoxUa(ua) || isSafariUa(ua)) {
    return "unsupported-browser";
  }
  if (isDesktopLinuxUa(ua) && isChromiumUa(ua)) {
    return "linux-experimental-flag";
  }
  return "api-missing";
}

export function webBluetoothI18nKey(reason: WebBluetoothBlockReason): string {
  switch (reason) {
    case "unsupported-browser":
      return "addConnection.validation.requiresWebBluetoothUnsupportedBrowser";
    case "linux-experimental-flag":
      return "addConnection.validation.requiresWebBluetoothLinux";
    default:
      return "addConnection.validation.requiresWebBluetooth";
  }
}
