import { DOCUMENT } from '@angular/common';
import { DestroyRef, inject, Injectable } from '@angular/core';
import { Subject } from 'rxjs';

const BROWSER_MARKER = 'godateer:browser-session-change';
const TAB_MARKER = 'godateer:tab-session-change';
const TAB_ACCOUNT = 'godateer:tab-account-hint';
const STALE = 'stale';

// Cross-tab messages announce a cookie change and contain no credentials or account identifiers.
@Injectable({ providedIn: 'root' })
export class BrowserSession {
  private readonly window = inject(DOCUMENT).defaultView;
  private readonly changed = new Subject<void>();
  private useShared = true;
  private marker = this.readShared() ?? '';
  private version = 0;
  private stale = false;
  private readonly channel = this.openChannel();
  readonly changes = this.changed.asObservable();

  constructor() {
    try {
      const last = this.window?.sessionStorage.getItem(TAB_MARKER);
      this.stale = last != null && last !== this.marker;
    } catch {
      // The caller verifies that tab storage is usable before restoring from a cookie.
    }
    const synchronize = () => { this.revision(); };
    this.window?.addEventListener('storage', synchronize);
    this.window?.addEventListener('focus', synchronize);
    this.window?.addEventListener('pageshow', synchronize);
    if (this.channel) {
      this.channel.onmessage = ({ data }: MessageEvent<{ marker?: unknown; stored?: unknown }>) => {
        if (typeof data?.marker !== 'string' || !data.marker || data.marker === this.marker) return;
        const current = this.readShared();
        if (data.stored === true && current !== undefined) {
          if (current !== this.marker) this.invalidate(current);
        } else {
          this.invalidate(current ?? data.marker);
        }
      };
    }
    inject(DestroyRef).onDestroy(() => {
      this.window?.removeEventListener('storage', synchronize);
      this.window?.removeEventListener('focus', synchronize);
      this.window?.removeEventListener('pageshow', synchronize);
      this.channel?.close();
    });
  }

  revision(): number {
    const marker = this.readShared();
    if (marker !== undefined && marker !== this.marker) {
      this.invalidate(marker);
    }
    return this.version;
  }

  canRestore(): boolean {
    this.revision();
    return !this.stale && this.readShared() !== undefined && this.saveTab(this.marker);
  }

  isStale(): boolean {
    this.revision();
    return this.stale;
  }

  hasSessionHistory(): boolean {
    this.revision();
    return this.marker !== '' || this.stale || this.accountHint() !== null;
  }

  accountHint(): string | null {
    try {
      return this.window?.sessionStorage.getItem(TAB_ACCOUNT) ?? null;
    } catch {
      return null;
    }
  }

  rememberAccount(id: string | null): void {
    try {
      if (id === null) this.window?.sessionStorage.removeItem(TAB_ACCOUNT);
      else this.window?.sessionStorage.setItem(TAB_ACCOUNT, id);
    } catch {
      // Session restoration will require sign-in when tab storage is unavailable.
    }
  }

  publishChange(): void {
    const marker = this.window?.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random()}`;
    this.marker = marker;
    this.version++;
    this.stale = false;
    try {
      this.window?.localStorage.setItem(BROWSER_MARKER, marker);
      this.useShared = true;
    } catch {
      // BroadcastChannel and the refresh account binding still work without shared storage.
      this.useShared = false;
    }
    this.saveTab(marker);
    try {
      this.channel?.postMessage({ marker, stored: this.useShared });
    } catch {
      // Storage events and request-time checks still detect changes.
    }
  }

  invalidate(marker = this.marker): void {
    this.marker = marker;
    this.stale = true;
    this.version++;
    this.saveTab(STALE);
    this.changed.next();
  }

  private openChannel(): BroadcastChannel | undefined {
    try {
      const Channel = this.window?.BroadcastChannel;
      return Channel ? new Channel(BROWSER_MARKER) : undefined;
    } catch {
      return undefined;
    }
  }

  private readShared(): string | undefined {
    try {
      return this.window && this.useShared ? this.window.localStorage.getItem(BROWSER_MARKER) ?? '' : undefined;
    } catch {
      return undefined;
    }
  }

  private saveTab(marker: string): boolean {
    try {
      if (!this.window) return false;
      this.window.sessionStorage.setItem(TAB_MARKER, marker);
      return true;
    } catch {
      return false;
    }
  }
}
