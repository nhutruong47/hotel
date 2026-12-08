import { describe, expect, it, vi } from 'vitest';
import {
    GOOGLE_IDENTITY_SRC,
    createGoogleIdentityLoader,
    createGoogleSignInController,
    googleButtonWidth,
    type GoogleAccountsId,
    type GoogleIdConfiguration,
    type GoogleWindow,
    type ScriptHost,
} from '../googleIdentity';

type FakeScript = Parameters<ScriptHost['head']['appendChild']>[0];

function fakeDocument() {
    const scripts: FakeScript[] = [];
    const doc: ScriptHost = {
        createElement: () => ({ src: '', async: false, defer: false, onload: null, onerror: null }),
        head: { appendChild: (node) => scripts.push(node) },
    };
    return { doc, scripts };
}

function fakeGoogleId(): GoogleAccountsId & { configs: GoogleIdConfiguration[] } {
    const configs: GoogleIdConfiguration[] = [];
    return {
        configs,
        initialize: (config) => configs.push(config),
        renderButton: vi.fn(),
    };
}

describe('Google Identity Services loader', () => {
    it('injects the official script once, even for concurrent callers', async () => {
        const win: GoogleWindow = {};
        const { doc, scripts } = fakeDocument();
        const load = createGoogleIdentityLoader(win, doc);

        const first = load();
        const second = load();
        expect(scripts).toHaveLength(1);
        expect(scripts[0].src).toBe(GOOGLE_IDENTITY_SRC);
        expect(scripts[0].async).toBe(true);

        const id = fakeGoogleId();
        win.google = { accounts: { id } };
        scripts[0].onload?.call(null, {});

        await expect(first).resolves.toBe(id);
        await expect(second).resolves.toBe(id);
    });

    it('does not inject anything when the script is already on the page', async () => {
        const id = fakeGoogleId();
        const { doc, scripts } = fakeDocument();
        const load = createGoogleIdentityLoader({ google: { accounts: { id } } }, doc);

        await expect(load()).resolves.toBe(id);
        expect(scripts).toHaveLength(0);
    });

    it('retries after a failed load instead of caching the failure', async () => {
        const win: GoogleWindow = {};
        const { doc, scripts } = fakeDocument();
        const load = createGoogleIdentityLoader(win, doc);

        const failed = load();
        scripts[0].onerror?.call(null, {});
        await expect(failed).rejects.toThrow('Could not load Google Identity Services');

        const retry = load();
        expect(scripts).toHaveLength(2);
        const id = fakeGoogleId();
        win.google = { accounts: { id } };
        scripts[1].onload?.call(null, {});
        await expect(retry).resolves.toBe(id);
    });

    it('rejects when the script loads but exposes no API', async () => {
        const { doc, scripts } = fakeDocument();
        const load = createGoogleIdentityLoader({}, doc);

        const pending = load();
        scripts[0].onload?.call(null, {});
        await expect(pending).rejects.toThrow('did not initialise');
    });
});

describe('Google sign-in controller', () => {
    it('initialises once per client id in popup mode without auto sign-in', () => {
        const id = fakeGoogleId();
        const controller = createGoogleSignInController();

        controller.init(id, 'client.apps.googleusercontent.com', () => undefined);
        controller.init(id, 'client.apps.googleusercontent.com', () => undefined);

        expect(id.configs).toHaveLength(1);
        expect(id.configs[0]).toMatchObject({
            client_id: 'client.apps.googleusercontent.com',
            ux_mode: 'popup',
            auto_select: false,
        });
    });

    it('hands the credential to the most recently registered button only', () => {
        const id = fakeGoogleId();
        const controller = createGoogleSignInController();
        const stale = vi.fn();
        const current = vi.fn();

        controller.init(id, 'client', stale);
        controller.init(id, 'client', current);
        id.configs[0].callback({ credential: 'header.payload.signature' });

        expect(current).toHaveBeenCalledWith('header.payload.signature');
        expect(stale).not.toHaveBeenCalled();
    });

    it('ignores callbacks without a credential (popup closed)', () => {
        const id = fakeGoogleId();
        const controller = createGoogleSignInController();
        const listener = vi.fn();

        controller.init(id, 'client', listener);
        id.configs[0].callback({});

        expect(listener).not.toHaveBeenCalled();
    });
});

describe('googleButtonWidth', () => {
    it('follows the container within the 200-400 px range Google supports', () => {
        expect(googleButtonWidth(352)).toBe(352);
        expect(googleButtonWidth(120)).toBe(200);
        expect(googleButtonWidth(900)).toBe(400);
        expect(googleButtonWidth(0)).toBe(320);
        expect(googleButtonWidth(Number.NaN)).toBe(320);
    });
});
