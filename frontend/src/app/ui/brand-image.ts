import { Directive, signal } from '@angular/core';

@Directive({
  selector: 'img[appBrandImage]',
  host: {
    'data-brand-image': '',
    '(error)': 'failed.set(true)',
    '[hidden]': 'failed()',
  },
})
export class BrandImage {
  protected readonly failed = signal(false);
}
