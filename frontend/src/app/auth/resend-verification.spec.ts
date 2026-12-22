import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';

describe('Resend verification email', () => {
  const endpoint = '/api/auth/resend-verification';
  let harness: RouterTestingHarness;
  let http: HttpTestingController;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create('/login');
    const link = harness.routeNativeElement!.querySelector<HTMLAnchorElement>('a[href="/resend-verification"]')!;
    expect(link.textContent).toContain('Resend verification email');
    await harness.navigateByUrl(link.pathname);
  });

  afterEach(() => http.verify());

  function submit(email: string): void {
    const page = harness.routeNativeElement!;
    const input = page.querySelector<HTMLInputElement>('#email')!;
    input.value = email;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    page.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    harness.detectChanges();
  }

  it('checks syntax before sending and shows one generic 202 message', () => {
    submit('invalid');
    http.expectNone(endpoint);
    expect(harness.routeNativeElement!.textContent).toContain('Enter a valid email address.');

    submit('Customer@example.test');
    const request = http.expectOne({ url: endpoint, method: 'POST' });
    expect(request.request.body).toEqual({ email: 'Customer@example.test' });
    expect(harness.routeNativeElement!.querySelector('fieldset')!.disabled).toBe(true);
    submit('Customer@example.test');
    http.expectNone(endpoint);
    request.flush({ message: 'Server text is not displayed.' }, { status: 202, statusText: 'Accepted' });
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent)
      .toContain('If email verification can proceed, you will receive a verification email.');
    expect(harness.routeNativeElement!.querySelector('form')).toBeNull();
  });

  it('permits retry after a transport failure', () => {
    submit('Customer@example.test');
    http.expectOne(endpoint).error(new ProgressEvent('error'));
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Your request could not be submitted. Try again.');
    submit('Customer@example.test');
    http.expectOne(endpoint).flush(null, { status: 202, statusText: 'Accepted' });
  });
});
