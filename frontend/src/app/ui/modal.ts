import { afterRenderEffect, Directive, ElementRef, inject, input, output } from '@angular/core';

@Directive({
  selector: 'dialog[appModal]',
  host: {
    '(cancel)': 'cancel($event)',
  },
})
export class Modal {
  readonly appModal = input.required<boolean>();
  readonly modalBusy = input(false);
  readonly dismissed = output<void>();
  private readonly dialog = inject<ElementRef<HTMLDialogElement>>(ElementRef).nativeElement;

  constructor() {
    afterRenderEffect(() => {
      if (this.appModal() && !this.dialog.open) this.dialog.showModal();
      else if (!this.appModal() && this.dialog.open) this.dialog.close();
    });
  }

  protected cancel(event: Event): void {
    event.preventDefault();
    if (!this.modalBusy()) this.dismissed.emit();
  }
}
