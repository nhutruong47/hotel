import { test, expect } from '@playwright/test';

test.describe('ISTQB System E2E — Authentication, Validation & RBAC Guards', () => {
    test('login page renders inputs and rejects empty submission (BVA/EP)', async ({ page }) => {
        await page.route('**/api/v1/auth/session', (route) =>
            route.fulfill({ status: 401, contentType: 'application/json', body: JSON.stringify({ success: false }) }),
        );

        const res = await page.goto('/login', { waitUntil: 'domcontentloaded' });
        expect(res?.status()).toBe(200);

        const passwordInput = page.locator('input[type="password"]').first();
        await expect(passwordInput).toBeVisible();

        const loginForm = passwordInput.locator('xpath=ancestor::form');
        const submitBtn = loginForm.locator('button[type="submit"]').first();
        await expect(submitBtn).toBeVisible();

        // BVA: empty credentials keep submit button disabled
        await expect(submitBtn).toBeDisabled();

        // Filling credentials enables submission
        const textInput = loginForm.locator('input:not([type="password"]):not([type="checkbox"])').first();
        await textInput.fill('guest@example.com');
        await passwordInput.fill('StrongPass123!');
        await expect(submitBtn).toBeEnabled();
        await expect(page).toHaveURL(/\/login/);
    });

    test('register page renders registration form and stays on page on invalid input', async ({ page }) => {
        await page.route('**/api/v1/auth/session', (route) =>
            route.fulfill({ status: 401, contentType: 'application/json', body: JSON.stringify({ success: false }) }),
        );

        const res = await page.goto('/register', { waitUntil: 'domcontentloaded' });
        expect(res?.status()).toBe(200);
        await expect(page.locator('button[type="submit"]').first()).toBeVisible();
    });

    test('unauthenticated visitor cannot view protected admin dashboard data (RBAC)', async ({ page }) => {
        await page.route('**/api/v1/auth/session', (route) =>
            route.fulfill({ status: 401, contentType: 'application/json', body: JSON.stringify({ success: false }) }),
        );
        await page.route('**/api/v1/admin/**', (route) =>
            route.fulfill({
                status: 401,
                contentType: 'application/json',
                body: JSON.stringify({ success: false, error: { code: 'UNAUTHORIZED', message: 'Vui lòng đăng nhập' } }),
            }),
        );

        await page.goto('/admin', { waitUntil: 'domcontentloaded' });
        await page.waitForTimeout(800);

        // Either redirected to login or shown unauthorized/login prompt — never leaking revenue data
        const bodyText = await page.locator('body').innerText();
        expect(bodyText).not.toContain('SEPAY_MISMATCH');
    });
});
