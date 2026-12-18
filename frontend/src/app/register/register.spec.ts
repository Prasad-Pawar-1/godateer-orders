import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { Register } from './register';

describe('Customer registration', () => {
  const password = ' ' + '🔒'.repeat(126) + ' ';
  const endpoint = '/api/auth/register';
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  let page: HTMLElement;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/register', Register);
    page = harness.routeNativeElement!;
  });

  afterEach(() => http.verify());

  function fill(name: string, email: string, value: string): void {
    const fields = { name, email, password: value };
    for (const [id, text] of Object.entries(fields)) {
      const input = page.querySelector<HTMLInputElement>('#' + id)!;
      input.value = text;
      input.dispatchEvent(new Event('input', { bubbles: true }));
    }
  }

  function submit(): void {
    page.querySelector('form')!.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));
    harness.detectChanges();
  }

  function request() {
    return http.expectOne({ method: 'POST', url: endpoint });
  }

  it('shows field errors and skips an invalid submission', () => {
    fill('  ', 'invalid', 'x'.repeat(129));
    submit();

    http.expectNone(endpoint);
    expect(page.querySelectorAll('[aria-invalid="true"]')).toHaveLength(3);
    expect(page.textContent).toContain('Use 15–128 characters.');
  });

  it.each(['{"message":"registered"}', '{"message":"duplicate"}'])(
    'submits once while pending and displays the generic 202 message for %s',
    (body) => {
      fill(' Customer ', ' Name.Test+shop@example.com ', password);
      submit();
      submit();
      const pending = request();
      expect(pending.request.body).toEqual({
        name: ' Customer ',
        email: ' Name.Test+shop@example.com ',
        password,
      });
      expect(page.querySelector('fieldset')?.disabled).toBe(true);
      expect(page.querySelector('[role="status"]')?.textContent).toContain('Submitting registration');

      pending.flush(body, { status: 202, statusText: 'Accepted' });
      harness.detectChanges();
      expect(page.querySelector('[role="status"]')?.textContent).toContain(
        'If registration can proceed, check your email for a verification link.',
      );
      expect(page.querySelector('form')).toBeNull();
      expect(page.querySelector('a[href="/login"]')?.textContent).toBe('Sign in');
      expect(page.textContent).toContain('Already have an account?');
    },
  );

  it.each([
    ['Enter a valid name, email and password (15–128 characters).',
      'Enter a valid name, email and password (15–128 characters).'],
    ['some unrecognized or sensitive detail', 'Check your name, email and password and try again.'],
  ])('handles a 400 response safely', (detail, expected) => {
    fill('Customer', 'customer@example.com', password);
    submit();
    request().flush(JSON.stringify({ detail }), { status: 400, statusText: 'Bad Request' });
    harness.detectChanges();

    expect(page.querySelector('[role="alert"]')?.textContent).toContain(expected);
    expect(page.querySelector('fieldset')?.disabled).toBe(false);
  });

  it.each([0, 503])('allows retry after a failure with status %s', (status) => {
    fill('Customer', 'customer@example.com', password);
    submit();
    const failed = request();
    if (status === 0) {
      failed.error(new ProgressEvent('error'));
    } else {
      failed.flush('unavailable', { status, statusText: 'Service Unavailable' });
    }
    harness.detectChanges();

    expect(page.querySelector('[role="alert"]')?.textContent).toContain('Try again.');
    submit();
    const retry = request();
    expect(retry.request.body.password).toBe(password);
    retry.flush(null, { status: 202, statusText: 'Accepted' });
  });
});
