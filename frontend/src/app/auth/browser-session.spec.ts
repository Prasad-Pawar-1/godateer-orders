import { TestBed } from '@angular/core/testing';
import { BrowserSession } from './browser-session';

const sharedKey = 'godateer:browser-session-change';
const tabKey = 'godateer:tab-session-change';

describe('Browser session coordination', () => {
  beforeEach(() => {
    localStorage.removeItem(sharedKey);
    sessionStorage.removeItem(tabKey);
    sessionStorage.removeItem('godateer:tab-account-hint');
  });

  it('uses BroadcastChannel for changes and shares only a non-credential marker', () => {
    const descriptor = Object.getOwnPropertyDescriptor(window, 'BroadcastChannel');
    const channel = { onmessage: (_event: MessageEvent) => {}, postMessage: vi.fn(), close: vi.fn() };
    Object.defineProperty(window, 'BroadcastChannel', {
      configurable: true,
      value: class { constructor() { return channel; } },
    });
    try {
      const browser = TestBed.inject(BrowserSession);
      const changed = vi.fn();
      browser.changes.subscribe(changed);
      browser.rememberAccount('123');
      browser.publishChange();
      const marker = localStorage.getItem(sharedKey);
      expect(marker).toBeTruthy();
      expect(channel.postMessage).toHaveBeenCalledExactlyOnceWith({ marker, stored: true });
      expect(browser.accountHint()).toBe('123');
      localStorage.setItem(sharedKey, 'next-marker');
      channel.onmessage(new MessageEvent('message', { data: { marker: 'next-marker', stored: true } }));
      expect(changed).toHaveBeenCalledOnce();
      expect(browser.canRestore()).toBe(false);
    } finally {
      if (descriptor) Object.defineProperty(window, 'BroadcastChannel', descriptor);
      else Reflect.deleteProperty(window, 'BroadcastChannel');
    }
  });

  it('requires explicit sign-in after a reload missed another tab signing in', () => {
    sessionStorage.setItem(tabKey, 'old-marker');
    localStorage.setItem(sharedKey, 'current-marker');
    const browser = TestBed.inject(BrowserSession);
    expect(browser.canRestore()).toBe(false);
    browser.publishChange();
    expect(browser.canRestore()).toBe(true);
  });

  it('declines automatic restoration when browser storage is unavailable', () => {
    const getItem = vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('Denied', 'SecurityError');
    });
    try {
      expect(TestBed.inject(BrowserSession).canRestore()).toBe(false);
    } finally {
      getItem.mockRestore();
    }
  });
});
