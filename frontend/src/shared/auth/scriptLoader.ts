/**
 * Loads a third-party sign-in SDK (Google Identity Services, Sign in with Apple JS) on
 * demand, only on pages that render its button. No SDK is bundled.
 */

interface ScriptElement {
    src: string;
    async: boolean;
    defer: boolean;
    crossOrigin?: string | null;
    onload: ((this: unknown, ev: unknown) => unknown) | null;
    onerror: ((this: unknown, ev: unknown) => unknown) | null;
}

/** The part of `document` the loader uses, so tests can pass a fake. */
export interface ScriptHost {
    createElement(tag: 'script'): ScriptElement;
    head: { appendChild(node: ScriptElement): unknown };
}

/**
 * Returns a loader that injects `src` at most once at a time and resolves with whatever
 * `ready()` finds once the script has run. A failed load (offline, blocked by an
 * extension) is not cached, so a later call retries.
 */
export function createScriptLoader<T>(src: string, ready: () => T | undefined, doc: ScriptHost, name: string) {
    let pending: Promise<T> | null = null;

    return function load(): Promise<T> {
        const loaded = ready();
        if (loaded) return Promise.resolve(loaded);
        if (pending) return pending;

        pending = new Promise<T>((resolve, reject) => {
            const script = doc.createElement('script');
            script.src = src;
            script.async = true;
            script.defer = true;
            script.onload = () => {
                const api = ready();
                if (api) resolve(api);
                else reject(new Error(`${name} did not initialise`));
            };
            script.onerror = () => reject(new Error(`Could not load ${name}`));
            doc.head.appendChild(script);
        }).catch((error: unknown) => {
            pending = null;
            throw error;
        });
        return pending;
    };
}
