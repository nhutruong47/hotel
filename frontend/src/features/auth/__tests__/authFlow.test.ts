import { describe, expect, it } from 'vitest';
import { appleRedirectUri, oauthSignInErrorMessage, postLoginPath } from '../authFlow';

describe('postLoginPath', () => {
    it('returns to the page that asked for sign-in', () => {
        expect(postLoginPath('/booking/checkout?villa=3', 'USER')).toBe('/booking/checkout?villa=3');
    });

    it('never redirects off-site', () => {
        for (const target of ['//evil.example', '/\\evil.example', 'https://evil.example', 'javascript:alert(1)']) {
            expect(postLoginPath(target, 'USER')).toBe('/account');
        }
    });

    it('sends staff to the admin console and guests to their account by default', () => {
        expect(postLoginPath('', 'ADMIN')).toBe('/admin');
        expect(postLoginPath(null, 'MANAGER')).toBe('/admin');
        expect(postLoginPath(undefined, 'STAFF')).toBe('/admin');
        expect(postLoginPath('', 'USER')).toBe('/account');
        expect(postLoginPath('', undefined)).toBe('/account');
    });
});

describe('oauthSignInErrorMessage', () => {
    it('explains why a staff account cannot use Google or Apple', () => {
        expect(oauthSignInErrorMessage({ status: 409, code: 'OAUTH_LINK_NOT_ALLOWED' }, true, 'Google'))
            .toContain('mật khẩu');
        expect(oauthSignInErrorMessage({ status: 409, code: 'OAUTH_LINK_NOT_ALLOWED' }, false, 'Apple'))
            .toBe('Staff accounts cannot sign in with Apple. Please use your username and password.');
    });

    it('maps the other backend codes and statuses', () => {
        expect(oauthSignInErrorMessage({ status: 403, code: 'ACCOUNT_DISABLED' }, true, 'Google')).toContain('khóa');
        expect(oauthSignInErrorMessage({ status: 401, code: 'OAUTH_EMAIL_NOT_VERIFIED' }, false, 'Google'))
            .toContain('not verified');
        expect(oauthSignInErrorMessage({ status: 503, code: 'OAUTH_PROVIDER_UNAVAILABLE' }, false, 'Apple'))
            .toBe('Apple sign-in is temporarily unavailable. Please try again later or use your password.');
        expect(oauthSignInErrorMessage({ status: 429, code: 'RATE_LIMITED' }, false, 'Google')).toContain('Too many');
    });

    it('asks to retry when the Apple nonce expired, and to allow pop-ups when blocked', () => {
        expect(oauthSignInErrorMessage({ status: 401, code: 'OAUTH_NONCE_INVALID' }, true, 'Apple'))
            .toContain('hết hạn');
        expect(oauthSignInErrorMessage({ code: 'POPUP_BLOCKED' }, false, 'Apple')).toContain('allow pop-ups');
    });

    it('falls back to a generic message without leaking details', () => {
        expect(oauthSignInErrorMessage({ status: 401, code: 'UNAUTHORIZED' }, true, 'Google'))
            .toBe('Không thể đăng nhập bằng Google. Vui lòng thử lại.');
        expect(oauthSignInErrorMessage(undefined, false, 'Apple')).toBe('Could not sign in with Apple. Please try again.');
    });
});

describe('appleRedirectUri', () => {
    it('always points at the login page, the one Return URL to register with Apple', () => {
        expect(appleRedirectUri('https://nhuvillas.vn')).toBe('https://nhuvillas.vn/login');
        expect(appleRedirectUri('https://nhuvillas.vn/')).toBe('https://nhuvillas.vn/login');
    });
});
