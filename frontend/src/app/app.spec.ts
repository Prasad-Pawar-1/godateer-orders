import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { App } from './app';

describe('App', () => {
  let http: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('shows loading and then displays the backend status', () => {
    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    const page = fixture.nativeElement as HTMLElement;
    const status = page.querySelector('[role="status"]');

    expect(page.querySelector('h1')?.textContent).toContain('Hello, frontend');
    expect(status?.textContent).toContain('Checking backend health');

    http.expectOne({ method: 'GET', url: '/actuator/health' }).flush({ status: 'UP' });
    fixture.detectChanges();

    expect(status?.textContent).toContain('Backend health: UP');
  });

  it('shows an error when the backend returns HTTP 503', () => {
    const fixture = TestBed.createComponent(App);
    const page = fixture.nativeElement as HTMLElement;

    http.expectOne({ method: 'GET', url: '/actuator/health' }).flush(
      { status: 'DOWN' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    fixture.detectChanges();

    expect(page.querySelector('[role="status"]')?.textContent).toContain(
      'Could not check backend health.',
    );
  });
});
