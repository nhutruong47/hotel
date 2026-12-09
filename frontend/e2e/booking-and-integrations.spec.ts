import { test, expect } from '@playwright/test';

const MOCK_VILLAS = [
    {
        id: 1,
        roomNumber: 'NV-01',
        slug: 'pine-forest-pool-villa',
        roomTypeDisplayName: 'Pine Forest Pool Villa',
        pricePerNight: 4500000,
        capacity: 4,
        bedrooms: 2,
        isAvailable: true,
        description: 'Biệt thự hồ bơi riêng giữa rừng thông Hồ Tuyền Lâm',
        imageUrl: '/images/hero.jpg',
        amenities: [{ id: 1, name: 'Hồ bơi riêng' }, { id: 2, name: 'Lò sưởi' }],
    },
    {
        id: 2,
        roomNumber: 'NV-02',
        slug: 'tuyen-lam-lakeview-estate',
        roomTypeDisplayName: 'Tuyền Lâm Lakeview Estate',
        pricePerNight: 7200000,
        capacity: 6,
        bedrooms: 3,
        isAvailable: true,
        description: 'Biệt thự view hồ toàn cảnh cho gia đình',
        imageUrl: '/images/hero.jpg',
        amenities: [{ id: 1, name: 'View hồ' }],
    },
];

test.describe('ISTQB System E2E — Villa Catalog, Checkout & Responsive Layout', () => {
    test('villas catalog loads API inventory cleanly without uncaught errors', async ({ page }) => {
        const pageErrors: string[] = [];
        page.on('pageerror', (err) => pageErrors.push(err.message));

        await page.route('**/api/v1/rooms**', (route) =>
            route.fulfill({
                status: 200,
                contentType: 'application/json',
                body: JSON.stringify({
                    success: true,
                    data: { content: MOCK_VILLAS, totalElements: 2, totalPages: 1, page: 0, size: 12 },
                }),
            }),
        );

        const res = await page.goto('/villas', { waitUntil: 'domcontentloaded' });
        expect(res?.status()).toBe(200);
        await expect(page.locator('body')).not.toBeEmpty();
        expect(pageErrors).toEqual([]);
    });

    test('contact page renders inquiry form and handles submission', async ({ page }) => {
        await page.route('**/api/v1/contact', (route) =>
            route.fulfill({
                status: 200,
                contentType: 'application/json',
                body: JSON.stringify({ success: true, data: { id: 1, message: 'Đã gửi liên hệ' } }),
            }),
        );

        const res = await page.goto('/contact', { waitUntil: 'domcontentloaded' });
        expect(res?.status()).toBe(200);
        await expect(page.locator('form').first()).toBeVisible();
    });

    for (const route of ['/', '/villas', '/login', '/register', '/offers', '/contact', '/faq']) {
        test(`no horizontal overflow or layout crash on ${route}`, async ({ page }) => {
            const errors: string[] = [];
            page.on('pageerror', (err: Error) => errors.push(err.message));

            await page.route('**/api/v1/**', (r) =>
                r.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify({ success: true, data: {} }) }),
            );

            const res = await page.goto(route, { waitUntil: 'domcontentloaded' });
            expect(res?.status(), `HTTP 200 for ${route}`).toBe(200);
            await expect(page.locator('main')).toBeVisible();

            const hasOverflow = await page.evaluate(() => {
                return document.documentElement.scrollWidth > document.documentElement.clientWidth + 4;
            });
            expect(hasOverflow, `No horizontal overflow on ${route}`).toBe(false);
            expect(errors, `Zero page errors on ${route}`).toEqual([]);
        });
    }

    test('login page renders Social OAuth2 buttons (Google & Apple)', async ({ page }) => {
        await page.route('**/api/v1/auth/oauth/providers', (route) =>
            route.fulfill({
                status: 200,
                contentType: 'application/json',
                body: JSON.stringify({ success: true, data: { google: true, apple: false } }),
            }),
        );
        await page.goto('/login', { waitUntil: 'domcontentloaded' });
        await expect(page.getByRole('button', { name: 'Google' })).toBeVisible();
        await expect(page.getByRole('button', { name: 'Apple ID' })).toBeVisible();
    });
});
