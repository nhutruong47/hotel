import { afterEach, describe, expect, it, vi } from 'vitest';
import type { ScriptHost } from '../../auth/scriptLoader';
import {
    CaptchaUnavailableError,
    TURNSTILE_SRC,
    captchaErrorMessage,
    createTokenSlot,
    createTurnstileLoader,
    type TurnstileApi,
    type TurnstileWindow,
} from '../turnstile';

type FakeScript = Parameters<ScriptHost['head']['appendChild']>[0];

function fakeDocument() {
    const scripts: FakeScript[] = [];
    const doc: ScriptHost = {
        createElement: () => ({ src: '', async: false, defer: false, onload: null, onerror: null }),
        head: { appendChild: (node) => scripts.push(node) },
    };
    return { doc, scripts };
}

const fakeApi: TurnstileApi = { render: () => 'w1', reset: () => undefined, remove: () => undefined };

describe('Turnstile loader', () => {
    it("injects Cloudflare's script once, in explicit-render mode", async () => {
        const win: TurnstileWindow = {};
        const { doc, scripts } = fakeDocument();
        const load = createTurnstileLoader(win, doc);

        const first = load();
        const second = load();
        expect(scripts).toHaveLength(1);
        expect(scripts[0].src).toBe(TURNSTILE_SRC);
        expect(TURNSTILE_SRC).toBe('https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit');

        win.turnstile = fakeApi;
        scripts[0].onload?.call(null, {});
        await expect(first).resolves.toBe(fakeApi);
        await expect(second).resolves.toBe(fakeApi);
    });

    it('reports a blocked script and retries on the next call', async () => {
        const { doc, scripts } = fakeDocument();
        const load = createTurnstileLoader({}, doc);
        const failed = load();
        scripts[0].onerror?.call(null, {});
        await expect(failed).rejects.toThrow('Could not load Cloudflare Turnstile');
        load();
        expect(scripts).toHaveLength(2);
    });
});

describe('token slot', () => {
    afterEach(() => {
        vi.useRealTimers();
    });

    it('hands each token to one request only', async () => {
        const slot = createTokenSlot();
        slot.put('token-1');
        await expect(slot.take()).resolves.toBe('token-1');

        const waiting = slot.take();
        slot.put('token-2');
        await expect(waiting).resolves.toBe('token-2');
    });

    it('serves concurrent requests in order, one token each', async () => {
        const slot = createTokenSlot();
        const a = slot.take();
        const b = slot.take();
        slot.put('first');
        slot.put('second');
        await expect(a).resolves.toBe('first');
        await expect(b).resolves.toBe('second');
    });

    it('drops an expired token', async () => {
        vi.useFakeTimers();
        const slot = createTokenSlot();
        slot.put('stale');
        slot.clear();
        const waiting = slot.take(1000);
        vi.advanceTimersByTime(1001);
        await expect(waiting).rejects.toMatchObject({ reason: 'timeout' });
    });

    it('fails waiting and later requests at once when the script cannot load, until a token arrives', async () => {
        const slot = createTokenSlot();
        const waiting = slot.take();
        slot.fail(new CaptchaUnavailableError('load'));
        await expect(waiting).rejects.toMatchObject({ reason: 'load' });
        await expect(slot.take()).rejects.toMatchObject({ reason: 'load' });

        slot.put('recovered');
        await expect(slot.take()).resolves.toBe('recovered');
    });
});

describe('captchaErrorMessage', () => {
    it('explains a blocked script, an unfinished check and a rejected token', () => {
        expect(captchaErrorMessage(new CaptchaUnavailableError('load'), true)).toContain('trình chặn quảng cáo');
        expect(captchaErrorMessage(new CaptchaUnavailableError('timeout'), false)).toContain('not finished');
        expect(captchaErrorMessage({ status: 403, code: 'CAPTCHA_INVALID' }, true))
            .toBe('Xác minh chống bot không thành công. Vui lòng thử lại.');
    });

    it('leaves other errors to the caller', () => {
        expect(captchaErrorMessage({ status: 409, code: 'USERNAME_TAKEN' }, true)).toBeNull();
        expect(captchaErrorMessage(new Error('network'), false)).toBeNull();
        expect(captchaErrorMessage(undefined, false)).toBeNull();
    });
});
