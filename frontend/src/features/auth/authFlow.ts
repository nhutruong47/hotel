/**
 * Pure helpers shared by password and Google sign-in (kept React-free for tests).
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

/** Messages for the error codes POST /auth/oauth/google returns (ADR-0013). */
export function googleSignInErrorMessage(error: ApiErrorLike | null | undefined, isVi: boolean): string {
    switch (error?.code) {
        case 'OAUTH_LINK_NOT_ALLOWED':
            return isVi
                ? 'Tài khoản nhân viên không đăng nhập bằng Google. Vui lòng dùng tên đăng nhập và mật khẩu.'
                : 'Staff accounts cannot sign in with Google. Please use your username and password.';
        case 'ACCOUNT_DISABLED':
            return isVi
                ? 'Tài khoản này đã bị khóa. Vui lòng liên hệ Nhu Villas để được hỗ trợ.'
                : 'This account has been disabled. Please contact Nhu Villas for help.';
        case 'OAUTH_EMAIL_NOT_VERIFIED':
            return isVi
                ? 'Email của tài khoản Google này chưa được xác minh.'
                : 'The email of this Google account is not verified.';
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
            ? 'Đăng nhập bằng Google tạm thời không khả dụng. Vui lòng thử lại sau hoặc dùng mật khẩu.'
            : 'Google sign-in is temporarily unavailable. Please try again later or use your password.';
    }
    return isVi
        ? 'Không thể đăng nhập bằng Google. Vui lòng thử lại.'
        : 'Could not sign in with Google. Please try again.';
}
