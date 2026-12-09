import { describe, expect, it } from 'vitest';
import { ApiError } from '../../../shared/api/client';
import { CaptchaUnavailableError } from '../../../shared/captcha/turnstile';
import type { TranslationKey } from '../../../shared/i18n/hooks';
import { translations } from '../../../shared/i18n/translations';
import { appleRedirectUri, authProblemText, oauthSignInErrorMessage, postLoginPath } from '../authFlow';

function translator(lang: 'vi' | 'en') {
    return (key: TranslationKey): string =>
        key.split('.').reduce<any>((node, part) => node?.[part], translations[lang]) ?? key;
}
const vi = translator('vi');
const en = translator('en');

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

describe('authProblemText', () => {
    it('words the same problem in the language chosen now, not when it happened', () => {
        const wrong = { error: new ApiError(401, 'INVALID_CREDENTIALS', 'Sai tên đăng nhập hoặc mật khẩu') };
        expect(authProblemText(wrong, 'vi', vi)).toBe('Sai tên đăng nhập hoặc mật khẩu');
        expect(authProblemText(wrong, 'en', en)).toBe('The username or password is incorrect.');
        const mismatch = { key: 'validation.passwordMatch' as const };
        expect(authProblemText(mismatch, 'vi', vi)).toBe(vi('validation.passwordMatch'));
        expect(authProblemText(mismatch, 'en', en)).toBe(en('validation.passwordMatch'));
    });

    it('prefers the captcha wording over the generic API one', () => {
        const rejected = { error: new ApiError(403, 'CAPTCHA_INVALID', 'Captcha verification failed') };
        expect(authProblemText(rejected, 'vi', vi)).toBe('Xác minh chống bot không thành công. Vui lòng thử lại.');
        expect(authProblemText({ error: new CaptchaUnavailableError('load') }, 'en', en)).toContain('could not load');
    });

    it('words Google / Apple failures for the provider and language', () => {
        const blocked = { oauth: { error: { code: 'POPUP_BLOCKED' }, provider: 'Apple' as const } };
        expect(authProblemText(blocked, 'en', en)).toContain('allow pop-ups');
        expect(authProblemText(blocked, 'vi', vi)).toContain('cửa sổ bật lên');
        const unknown = { oauth: { error: null, provider: 'Google' as const } };
        expect(authProblemText(unknown, 'en', en)).toBe('Could not sign in with Google. Please try again.');
    });

    it('hides the server English for Vietnamese guests and network errors for everyone', () => {
        const validation = { error: new ApiError(400, 'VALIDATION_FAILED', 'Validation failed') };
        expect(authProblemText(validation, 'vi', vi)).toBe(vi('errors.api.validation'));
        expect(authProblemText({ error: new TypeError('Failed to fetch') }, 'en', en)).toBe(en('errors.api.network'));
    });
});

describe('appleRedirectUri', () => {
    it('always points at the login page, the one Return URL to register with Apple', () => {
        expect(appleRedirectUri('https://nhuvillas.vn')).toBe('https://nhuvillas.vn/login');
        expect(appleRedirectUri('https://nhuvillas.vn/')).toBe('https://nhuvillas.vn/login');
    });
});
