import { expect, test } from '@playwright/test';

test('login shows Arabic guidance for OPERATION_NOT_ALLOWED', async ({ page }) => {
  await page.route('**/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword**', async route => {
    await route.fulfill({
      status: 400,
      contentType: 'application/json',
      body: JSON.stringify({
        error: { code: 400, message: 'OPERATION_NOT_ALLOWED' },
      }),
    });
  });

  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill('auth-error-test@imi.test');
  await page.getByLabel('كلمة المرور', { exact: true }).fill('IMI-Emulator-Password-2026!');
  await page.getByRole('button', { name: 'تسجيل الدخول' }).click();

  await expect(page.locator('p[role="alert"]')).toContainText(
    'تسجيل الدخول بالبريد الإلكتروني وكلمة المرور غير مفعّل في Firebase.',
  );
  await expect(page.locator('p[role="alert"]')).not.toContainText('OPERATION_NOT_ALLOWED');
});

test('login shows Arabic guidance for CONFIGURATION_NOT_FOUND', async ({ page }) => {
  await page.route('**/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword**', async route => {
    await route.fulfill({
      status: 400,
      contentType: 'application/json',
      body: JSON.stringify({
        error: { code: 400, message: 'CONFIGURATION_NOT_FOUND' },
      }),
    });
  });

  await page.goto('/login');
  await page.getByLabel('البريد الإلكتروني').fill('auth-error-test@imi.test');
  await page.getByLabel('كلمة المرور', { exact: true }).fill('IMI-Emulator-Password-2026!');
  await page.getByRole('button', { name: 'تسجيل الدخول' }).click();

  await expect(page.locator('p[role="alert"]')).toContainText(
    'خدمة تسجيل الدخول بالبريد الإلكتروني غير مكتملة الإعداد في Firebase.',
  );
  await expect(page.locator('p[role="alert"]')).not.toContainText('CONFIGURATION_NOT_FOUND');
});
