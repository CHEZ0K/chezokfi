package com.quackify.backend.core.webview

import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.quackify.backend.core.util.runSuspendCatching

/** The origins the signup pages live on. */
private const val ACCOUNTS_ORIGIN = "https://accounts.spotify.com"

/** The current signup form is served from the www marketing host. */
private const val WWW_ORIGIN = "https://www.spotify.com"

/**
 * The signup form's birth-month dropdown, restyled: the stock `<select>`
 * becomes a themed combobox that opens a bottom sheet instead — the same
 * dark sheet language the app's own pickers speak. The script waits for the
 * form to appear, hides the native select behind the wrapper, and keeps
 * watching the DOM so Spotify re-rendering the form gets the picker back.
 * Selection still lands on the real `<select>` and fires its `change`, so
 * the signup flow itself never notices the swap.
 */
object SignupMonthPicker {

    /**
     * Registers the picker at document-start on the accounts and www
     * origins, ahead of the page's own scripts. On www the script itself
     * bails unless the path looks like the signup form. Returns false when
     * the WebView provider does not support document-start injection; the
     * caller then falls back to evaluating [CONTENT] from `onPageStarted`
     * on signup pages.
     */
    fun install(view: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        return runSuspendCatching {
            WebViewCompat.addDocumentStartJavaScript(view, CONTENT, setOf(ACCOUNTS_ORIGIN, WWW_ORIGIN))
        }.isSuccess
    }

    val CONTENT = """
        (() => {
          if (window.__scmInstalled === true) {
            try { window.AndroidBridge?.onMonthInject?.('already-installed', ''); } catch (e) {}
            return 'already-installed';
          }

          if (location.hostname === 'www.spotify.com' &&
              location.pathname.toLowerCase().indexOf('signup') < 0) {
            return 'not-signup';
          }

          const MAX_WAIT_MS = 15000;
          const POLL_MS     = 300;
          const DEBOUNCE_MS = 500;

          const startedAt = Date.now();
          let timer = null;
          let done  = false;

          const finish = (status, detail) => {
            if (done) return;
            done = true;
            if (timer) { clearInterval(timer); timer = null; }
            console.log('[SCM] ' + status + (detail ? ': ' + detail : ''));
            try { window.AndroidBridge?.onMonthInject?.(status, detail || ''); } catch (e) {}
          };

          function inject(select) {
            document.getElementById('spotify-custom-month')?.remove();
            document.getElementById('spotify-custom-month-overlay')?.remove();
            document.getElementById('spotify-custom-month-style')?.remove();
            document.body.style.overflow = '';

            const wrapper = document.createElement('div');
            wrapper.id = 'spotify-custom-month';
            wrapper.className = 'scm-wrapper';
            wrapper.tabIndex = 0;
            wrapper.setAttribute('role', 'combobox');
            wrapper.setAttribute('aria-haspopup', 'listbox');
            wrapper.setAttribute('aria-expanded', 'false');
            wrapper.innerHTML = `<span class="scm-label"></span><span class="scm-arrow"><svg viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path d="M2.793 8.043a1 1 0 0 1 1.414 0L12 15.836l7.793-7.793a1 1 0 1 1 1.414 1.414L12 18.664 2.793 9.457a1 1 0 0 0 0-1.414" fill="currentColor"/></svg></span>`;
            const labelEl = wrapper.querySelector('.scm-label');

            const updateLabel = () => {
              const opt = select.options[select.selectedIndex];
              if (!select.value || !opt) {
                labelEl.textContent = 'Month';
                labelEl.classList.add('scm-placeholder');
              } else {
                labelEl.textContent = opt.text;
                labelEl.classList.remove('scm-placeholder');
              }
            };
            updateLabel();

            select.style.position = 'absolute';
            select.style.opacity = '0';
            select.style.pointerEvents = 'none';
            select.style.width = '1px';
            select.style.height = '1px';
            select.style.overflow = 'hidden';
            select.setAttribute('aria-hidden', 'true');
            select.tabIndex = -1;

            select.parentElement.insertBefore(wrapper, select);

            const overlay = document.createElement('div');
            overlay.id = 'spotify-custom-month-overlay';
            overlay.className = 'scm-overlay';
            overlay.innerHTML = `<div class="scm-sheet" role="dialog" aria-modal="true" aria-label="Select month"><div class="scm-header"><div class="scm-grabber"></div><div class="scm-title">Select month</div></div><div class="scm-list" role="listbox" aria-label="Month"></div></div>`;
            document.body.appendChild(overlay);
            const sheet = overlay.querySelector('.scm-sheet');
            const list  = overlay.querySelector('.scm-list');

            Array.from(select.options).forEach(opt => {
              if (!opt.value) return;
              const item = document.createElement('div');
              item.className = 'scm-option';
              item.dataset.value = opt.value;
              item.setAttribute('role', 'option');
              item.tabIndex = -1;
              item.textContent = opt.text;
              if (opt.value === select.value) {
                item.classList.add('scm-selected');
                item.setAttribute('aria-selected', 'true');
              }
              item.addEventListener('click', () => {
                select.value = opt.value;
                select.dispatchEvent(new Event('change', { bubbles: true }));
                updateLabel();
                list.querySelectorAll('.scm-option').forEach(o => {
                  const isSel = o.dataset.value === opt.value;
                  o.classList.toggle('scm-selected', isSel);
                  o.setAttribute('aria-selected', isSel ? 'true' : 'false');
                });
                close();
                wrapper.focus();
              });
              list.appendChild(item);
            });

            let savedOverflow = '';
            function open() {
              savedOverflow = document.body.style.overflow;
              document.body.style.overflow = 'hidden';
              overlay.classList.add('scm-open');
              wrapper.setAttribute('aria-expanded', 'true');
              const sel = list.querySelector('.scm-selected') || list.firstElementChild;
              if (sel) {
                sel.scrollIntoView({ block: 'center' });
                sel.focus({ preventScroll: true });
              }
            }
            function close() {
              overlay.classList.remove('scm-open');
              wrapper.setAttribute('aria-expanded', 'false');
              document.body.style.overflow = savedOverflow || '';
            }

            wrapper.addEventListener('click', open);
            wrapper.addEventListener('keydown', (e) => {
              if (['Enter', ' ', 'ArrowDown'].includes(e.key)) { e.preventDefault(); open(); }
            });

            overlay.addEventListener('click', (e) => { if (e.target === overlay) close(); });

            sheet.addEventListener('keydown', (e) => {
              const opts = Array.from(list.querySelectorAll('.scm-option'));
              const i = opts.indexOf(document.activeElement);
              if (e.key === 'ArrowDown') {
                e.preventDefault();
                (opts[Math.min(i + 1, opts.length - 1)] || opts[0])?.focus();
              } else if (e.key === 'ArrowUp') {
                e.preventDefault();
                (opts[Math.max(i - 1, 0)] || opts[0])?.focus();
              } else if (e.key === 'Escape') {
                e.preventDefault();
                close();
                wrapper.focus();
              } else if (e.key === 'Enter' || e.key === ' ') {
                e.preventDefault();
                if (document.activeElement?.classList.contains('scm-option')) document.activeElement.click();
              }
            });

            const style = document.createElement('style');
            style.id = 'spotify-custom-month-style';
            style.textContent = `.scm-wrapper{position:relative;width:100%;min-height:48px;padding:12px 44px 12px 14px;font-size:16px;line-height:1.25;border-radius:8px;background:#121212;color:#fff;border:1px solid #727272;box-sizing:border-box;cursor:pointer;display:flex;align-items:center;user-select:none;-webkit-tap-highlight-color:transparent;transition:border-color .15s ease;font-family:inherit}.scm-wrapper:hover{border-color:#a7a7a7}.scm-wrapper:focus,.scm-wrapper:focus-visible{border-color:#fff;outline:2px solid #fff;outline-offset:1px}.scm-label{flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.scm-label.scm-placeholder{color:#a7a7a7}.scm-arrow{position:absolute;right:14px;top:50%;transform:translateY(-50%);color:#b3b3b3;pointer-events:none;display:flex;transition:transform .2s ease}.scm-wrapper[aria-expanded="true"] .scm-arrow{transform:translateY(-50%) rotate(180deg)}.scm-overlay{position:fixed;inset:0;background:rgba(0,0,0,.6);z-index:2147483647;opacity:0;pointer-events:none;transition:opacity .2s ease;display:flex;align-items:flex-end;justify-content:center}.scm-overlay.scm-open{opacity:1;pointer-events:auto}.scm-sheet{width:100%;max-width:520px;max-height:75vh;max-height:75dvh;background:#1f1f1f;border-radius:16px 16px 0 0;display:flex;flex-direction:column;transform:translateY(100%);transition:transform .28s cubic-bezier(.2,.8,.2,1);box-shadow:0 -8px 32px rgba(0,0,0,.6);padding-bottom:env(safe-area-inset-bottom,0);font-family:inherit}.scm-overlay.scm-open .scm-sheet{transform:translateY(0)}.scm-header{flex-shrink:0;padding:8px 0 4px;border-bottom:1px solid rgba(255,255,255,.08)}.scm-grabber{width:40px;height:4px;background:#535353;border-radius:2px;margin:4px auto 10px}.scm-title{padding:0 20px 12px;font-size:13px;color:#a7a7a7;text-transform:uppercase;letter-spacing:.06em;font-weight:600}.scm-list{flex:1;overflow-y:auto;-webkit-overflow-scrolling:touch;overscroll-behavior:contain;padding:8px 0}.scm-option{padding:15px 20px;color:#fff;font-size:16px;cursor:pointer;display:flex;align-items:center;justify-content:space-between;-webkit-tap-highlight-color:transparent;outline:none}.scm-option:hover,.scm-option:focus,.scm-option:active{background:#2a2a2a}.scm-option.scm-selected{color:#1ed760;font-weight:600}.scm-option.scm-selected::after{content:'✓';font-size:18px}@media (min-width:640px){.scm-overlay{align-items:center}.scm-sheet{border-radius:16px;max-height:70vh}}`;
            document.head.appendChild(style);
          }

          function attempt() {
            if (done) return;
            if (document.getElementById('spotify-custom-month')) { finish('already-injected'); return; }
            const select = document.querySelector('select#month');
            if (!select) {
              if (Date.now() - startedAt > MAX_WAIT_MS) finish('error', 'timeout waiting for #month');
              return;
            }
            try { inject(select); finish('ok'); }
            catch (e) { finish('error', e?.message || String(e)); }
          }

          attempt();
          if (!done) timer = setInterval(attempt, POLL_MS);

          let debounceTimer = null;
          const observer = new MutationObserver(() => {
            if (document.getElementById('spotify-custom-month')) return;
            if (debounceTimer) return;
            debounceTimer = setTimeout(() => {
              debounceTimer = null;
              if (document.getElementById('spotify-custom-month')) return;
              const select = document.querySelector('select#month');
              if (!select) return;
              try {
                inject(select);
                console.log('[SCM] re-injected');
                try { window.AndroidBridge?.onMonthInject?.('re-injected', ''); } catch (e) {}
              } catch (e) { console.warn('[SCM] re-inject failed:', e); }
            }, DEBOUNCE_MS);
          });

          observer.observe(document.documentElement, { childList: true, subtree: true });
          window.__scmObserver = observer;
          window.__scmInstalled = true;

          return done ? 'done' : 'pending';
        })();
    """
}
