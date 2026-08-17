import { describe, expect, it } from "vitest";
import {
  getWebBluetoothBlockReason,
  hasWebBluetoothApi,
  webBluetoothI18nKey,
} from "./webBluetoothSupport.ts";

describe("hasWebBluetoothApi", () => {
  it("is false when navigator is missing", () => {
    expect(hasWebBluetoothApi(undefined)).toBe(false);
  });

  it("is false when bluetooth is absent", () => {
    expect(hasWebBluetoothApi({ userAgent: "Mozilla/5.0" })).toBe(false);
  });

  it("is false when bluetooth is null", () => {
    expect(hasWebBluetoothApi({ bluetooth: null, userAgent: "x" })).toBe(false);
  });

  it("is true when bluetooth is present", () => {
    expect(hasWebBluetoothApi({ bluetooth: {}, userAgent: "x" })).toBe(true);
  });
});

describe("getWebBluetoothBlockReason", () => {
  it("returns none when the API is present", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          bluetooth: {},
          userAgent: "Mozilla/5.0 (X11; Linux x86_64) Chrome/120.0.0.0",
        },
        true,
      ),
    ).toBe("none");
  });

  it("returns insecure-context before browser-specific reasons", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (X11; Linux x86_64; rv:128.0) Gecko/20100101 Firefox/128.0",
        },
        false,
      ),
    ).toBe("insecure-context");
  });

  it("detects Firefox even on Linux", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (X11; Linux x86_64; rv:128.0) Gecko/20100101 Firefox/128.0",
        },
        true,
      ),
    ).toBe("unsupported-browser");
  });

  it("detects Safari", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_0) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15",
        },
        true,
      ),
    ).toBe("unsupported-browser");
  });

  it("detects Ubuntu Chromium on Linux without the experimental flag", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Ubuntu Chromium/131.0.6778.85 Chrome/131.0.6778.85 Safari/537.36",
        },
        true,
      ),
    ).toBe("linux-experimental-flag");
  });

  it("detects Chrome on Linux without the experimental flag", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        },
        true,
      ),
    ).toBe("linux-experimental-flag");
  });

  it("does not treat Android Chrome as Linux desktop", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
        },
        true,
      ),
    ).toBe("api-missing");
  });

  it("detects Edge on Linux the same way as Chrome", () => {
    expect(
      getWebBluetoothBlockReason(
        {
          userAgent:
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0",
        },
        true,
      ),
    ).toBe("linux-experimental-flag");
  });
});

describe("webBluetoothI18nKey", () => {
  it("maps linux and unsupported browsers to dedicated copy", () => {
    expect(webBluetoothI18nKey("linux-experimental-flag")).toContain("Linux");
    expect(webBluetoothI18nKey("unsupported-browser")).toContain(
      "UnsupportedBrowser",
    );
    expect(webBluetoothI18nKey("api-missing")).toBe(
      "addConnection.validation.requiresWebBluetooth",
    );
  });
});
