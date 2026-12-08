/**
 * Pure helpers shared by password, Google and Apple sign-in (kept React-free for tests).
 */

const STAFF_ROLES = ['STAFF', 'MANAGER', 'ADMIN'];

/**
 * Where to go after signing in. `?redirect=` is honoured only for same-site paths:
 * "//host" and "/\host" are protocol-relative URLs in browsers (open redirect).
 */
export function postLoginPath(redirectTo: string | null | undefined, role: string | null | undefined): string {
    const target = redirectTo ?? '';
    const sameSite =
        target.startsWith('/') && !target.startsWith('//') && !target.startsWith('/\\');
    if (sameSite) return target;
    return STAFF_ROLES.includes(role ?? '') ? '/admin' : '/account';
}

export interface ApiErrorLike {
    status?: number;
    code?: string;
}

export type OAuthProviderName = 'Google' | 'Apple';

/**
 * Messages for the error codes POST /auth/oauth/{google,apple} returns (ADR-0013), plus
 * POPUP_BLOCKED, which the Apple button reports when the browser blocks Apple's popup.
 */
export function oauthSignInErrorMessage(
    error: ApiErrorLike | null | undefined,
    isVi: boolean,
    provider: OAuthProviderName,
): string {
    switch (error?.code) {
        case 'OAUTH_LINK_NOT_ALLOWED':
            return isVi
                ? `Tài khoản nhân viên không đăng nhập bằng ${provider}. Vui lòng dùng tên đăng nhập và mật khẩu.`
                : `Staff accounts cannot sign in with ${provider}. Please use your username and password.`;
        case 'ACCOUNT_DISABLED':
            return isVi
                ? 'Tài khoản này đã bị khóa. Vui lòng liên hệ Nhu Villas để được hỗ trợ.'
                : 'This account has been disabled. Please contact Nhu Villas for help.';
        case 'OAUTH_EMAIL_NOT_VERIFIED':
            return isVi
                ? `Email của tài khoản ${provider} này chưa được xác minh.`
                : `The email of this ${provider} account is not verified.`;
        case 'OAUTH_NONCE_INVALID':
            return isVi
                ? 'Phiên đăng nhập đã hết hạn. Vui lòng bấm lại nút đăng nhập.'
                : 'The sign-in session expired. Please press the sign-in button again.';
        case 'POPUP_BLOCKED':
            return isVi
                ? `Trình duyệt đã chặn cửa sổ đăng nhập ${provider}. Vui lòng cho phép cửa sổ bật lên rồi thử lại.`
                : `The browser blocked the ${provider} sign-in window. Please allow pop-ups and try again.`;
        default:
            break;
    }
    if (error?.status === 429) {
        return isVi
            ? 'Quý khách thử quá nhiều lần. Vui lòng đợi một lát rồi thử lại.'
            : 'Too many attempts. Please wait a moment and try again.';
    }
    if (error?.code === 'OAUTH_PROVIDER_UNAVAILABLE' || error?.status === 503) {
        return isVi
            ? `Đăng nhập bằng ${provider} tạm thời không khả dụng. Vui lòng thử lại sau hoặc dùng mật khẩu.`
            : `${provider} sign-in is temporarily unavailable. Please try again later or use your password.`;
    }
    return isVi
        ? `Không thể đăng nhập bằng ${provider}. Vui lòng thử lại.`
        : `Could not sign in with ${provider}. Please try again.`;
}

/**
 * The redirect URI given to Apple. Popup mode never navigates to it, but Apple still
 * requires it to be one of the Services ID's registered Return URLs, so both pages use
 * the login URL: register https://<domain>/login once.
 */
export function appleRedirectUri(origin: string): string {
    return `${origin.replace(/\/+$/, '')}/login`;
}
