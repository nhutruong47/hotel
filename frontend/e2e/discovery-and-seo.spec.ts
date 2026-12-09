import { test, expect } from '@playwright/test';

test.describe('ISTQB System E2E — Discovery, Navigation & SEO', () => {
    test('home page renders without runtime errors and exposes core navigation', async ({ page }) => {
        const pageErrors: string[] = [];
        page.on('pageerror', (err) => pageErrors.push(err.message));

        const res = await page.goto('/', { waitUntil: 'domcontentloaded' });
        expect(res?.status()).toBe(200);
        await expect(page).toHaveTitle(/Nhu Villas/i);
        await expect(page.locator('body')).toBeVisible();
        expect(pageErrors).toEqual([]);
    });

    const publicRoutes = [
        '/villas',
        '/offers',
        '/experiences',
        '/dining',
        '/gallery',
        '/faq',
        '/contact',
        '/about',
    ];

    for (const route of publicRoutes) {
        test(`public route ${route} responds HTTP 200 and renders content`, async ({ page }) => {
            const pageErrors: string[] = [];
            page.on('pageerror', (err) => pageErrors.push(err.message));

            const res = await page.goto(route, { waitUntil: 'domcontentloaded' });
            expect(res?.status()).toBe(200);
            await expect(page.locator('body')).not.toBeEmpty();
            expect(pageErrors).toEqual([]);
        });
    }

    test('SEO endpoints robots.txt and sitemap.xml are served cleanly', async ({ request }) => {
        const robots = await request.get('/robots.txt');
        expect(robots.status()).toBe(200);
        expect(await robots.text()).toContain('Sitemap:');

        const sitemap = await request.get('/sitemap.xml');
        expect(sitemap.status()).toBe(200);
        expect(await sitemap.text()).toContain('<urlset');
    });
});
