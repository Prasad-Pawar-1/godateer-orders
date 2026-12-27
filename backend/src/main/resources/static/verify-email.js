const token = window.location.hash.slice(1);
window.history.replaceState(null, '', window.location.pathname);

const form = document.getElementById('verification-form');
const password = document.getElementById('password');
const button = form.querySelector('button');
const status = document.getElementById('status');
const error = document.getElementById('password-error');

function validatePassword() {
  const length = [...password.value].length;
  error.textContent = length === 0 ? '* Enter your signup password.'
    : length < 15 || length > 128 ? '* Use 15–128 characters.' : '';
  password.setAttribute('aria-invalid', String(!!error.textContent));
  if (error.textContent) password.setAttribute('aria-describedby', error.id);
  else password.removeAttribute('aria-describedby');
  return !error.textContent;
}

password.addEventListener('blur', () => { if (!button.disabled) validatePassword(); });
password.addEventListener('input', () => { if (error.textContent) validatePassword(); });

if (/^[A-Za-z0-9_-]{43}$/.test(token)) {
  form.hidden = false;
} else {
  status.textContent = 'Open the verification link from your email.';
}

form.addEventListener('submit', async (event) => {
  event.preventDefault();
  if (button.disabled) return;
  if (!validatePassword()) {
    password.focus();
    password.scrollIntoView({ block: 'nearest' });
    return;
  }
  button.disabled = true;
  status.textContent = 'Verifying…';
  try {
    const response = await fetch('/api/auth/verify-email', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ token, password: password.value }),
    });
    if (response.status === 204) {
      form.hidden = true;
      status.textContent = 'Your email is verified.';
    } else if (response.status === 400) {
      status.textContent = 'Verification failed. Check the link and signup password.';
    } else {
      status.textContent = 'Verification is temporarily unavailable. Try again.';
    }
  } catch {
    status.textContent = 'Verification is temporarily unavailable. Try again.';
  } finally {
    password.value = '';
    button.disabled = false;
  }
});
