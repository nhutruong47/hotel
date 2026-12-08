import { describe, expect, it } from 'vitest';
import {
    APPLE_ID_SRC,
    appleFullName,
    appleSignInFailure,
    createAppleIdLoader,
    randomState,
    type AppleAuth,
    type AppleWindow,
} from '../appleIdentity';
import type { ScriptHost } from '../scriptLoader';

type FakeScript = Parameters<ScriptHost['head']['appendChild']>[0];

function fakeDocument() {
    const scripts: FakeScript[] = [];
    const doc: ScriptHost = {
        createElement: () => ({ src: '', async: false, defer: false, onload: null, onerror: null }),
        head: { appendChild: (node) => scripts.push(node) },
    };
    return { doc, scripts };
}

const fakeAuth: AppleAuth = {
    init: () => undefined,
    signIn: () => Promise.reject({ error: 'popup_closed_by_user' }),
};

describe('Sign in with Apple JS loader', () => {
    it("injects Apple's official script once and resolves with AppleID.auth", async () => {
        const win: AppleWindow = {};
        const { doc, scripts } = fakeDocument();
        const load = createAppleIdLoader(win, doc);

        const first = load();
        const second = load();
        expect(scripts).toHaveLength(1);
        expect(scripts[0].src).toBe(APPLE_ID_SRC);
        expect(APPLE_ID_SRC.startsWith('https://appleid.cdn-apple.com/')).toBe(true);

        win.AppleID = { auth: fakeAuth };
        scripts[0].onload?.call(null, {});
        await expect(first).resolves.toBe(fakeAuth);
        await expect(second).resolves.toBe(fakeAuth);
        await expect(load()).resolves.toBe(fakeAuth);
        expect(scripts).toHaveLength(1);
    });

    it('retries after the script fails to load', async () => {
        const win: AppleWindow = {};
        const { doc, scripts } = fakeDocument();
        const load = createAppleIdLoader(win, doc);

        const failed = load();
        scripts[0].onerror?.call(null, {});
        await expect(failed).rejects.toThrow('Could not load Sign in with Apple JS');

        const retry = load();
        expect(scripts).toHaveLength(2);
        win.AppleID = { auth: fakeAuth };
        scripts[1].onload?.call(null, {});
        await expect(retry).resolves.toBe(fakeAuth);
    });

    it('rejects when the script loads but AppleID never appears', async () => {
        const { doc, scripts } = fakeDocument();
        const pending = createAppleIdLoader({}, doc)();
        scripts[0].onload?.call(null, {});
        await expect(pending).rejects.toThrow('did not initialise');
    });
});

describe('appleFullName', () => {
    const user = { name: { firstName: ' Văn An ', lastName: 'Nguyễn' }, email: 'an@privaterelay.appleid.com' };

    it('puts the family name first in Vietnamese and last in English', () => {
        expect(appleFullName(user, 'vi')).toBe('Nguyễn Văn An');
        expect(appleFullName(user, 'en')).toBe('Văn An Nguyễn');
    });

    it('is undefined when Apple sent no name (every sign-in after the first)', () => {
        expect(appleFullName(undefined, 'vi')).toBeUndefined();
        expect(appleFullName({ email: 'x@example.com' }, 'en')).toBeUndefined();
        expect(appleFullName({ name: { firstName: ' ', lastName: '' } }, 'en')).toBeUndefined();
        expect(appleFullName({ name: { firstName: 'An' } }, 'vi')).toBe('An');
    });
});

describe('appleSignInFailure', () => {
    it('treats closing or cancelling the popup as a quiet cancel', () => {
        expect(appleSignInFailure({ error: 'popup_closed_by_user' })).toBe('cancelled');
        expect(appleSignInFailure({ error: 'user_cancelled_authorize' })).toBe('cancelled');
        expect(appleSignInFailure({ error: 'user_trigger_new_signin_flow' })).toBe('cancelled');
    });

    it('recognises a blocked popup and anything else as a failure', () => {
        expect(appleSignInFailure({ error: 'popup_blocked_by_browser' })).toBe('popup_blocked');
        expect(appleSignInFailure({ error: 'invalid_request' })).toBe('failed');
        expect(appleSignInFailure(new Error('network'))).toBe('failed');
        expect(appleSignInFailure(undefined)).toBe('failed');
    });
});

describe('randomState', () => {
    it('is 32 hex characters from the platform CSPRNG and differs per call', () => {
        const a = randomState();
        expect(a).toMatch(/^[0-9a-f]{32}$/);
        expect(randomState()).not.toBe(a);
        expect(randomState({ getRandomValues: <T extends ArrayBufferView | null>(arr: T) => arr })).toBe('0'.repeat(32));
    });
});
