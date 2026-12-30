import { NgOptimizedImage } from '@angular/common';
import { ChangeDetectionStrategy, Component } from '@angular/core';
import { BrandImage } from './brand-image';

@Component({
  selector: 'app-brand-lockup',
  imports: [BrandImage, NgOptimizedImage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <img appBrandImage ngSrc="brand/godateer-lockup.webp" width="480" height="480" priority
      alt="Godateer Fresh Oyster Mushrooms, ताजे ऑयस्टर मशरूम">
  `,
  styles: `
    :host { display: block; }
    img {
      display: block;
      inline-size: min(100%, clamp(11rem, 38vw, 14rem));
      block-size: auto;
      margin-block-end: .9rem;
      border-radius: var(--radius);
    }
  `,
})
export class BrandLockup {}
