/**
 * X-Web File Explorer — Clean Classic File Manager Client
 * 100% offline, zero external dependencies, progressive batched rendering.
 */

let currentPath = '/';

const BATCH_INITIAL = 120;
const BATCH_STEP = 150;
const SEARCH_DEBOUNCE_MS = 180;

const state = {
  isDualPane: false,
  pane1: createPaneState('/'),
  pane2: createPaneState('/'),
  activePaneId: 1,
  currentEditingFile: null,
  lightboxImages: [],
  lightboxIndex: 0,
  deviceInfo: null,
  readOnlyMode: false,
  uploadOnlyMode: false,
  requirePin: false,
  language: 'en',
  maxUploadBytes: 0
};

function createPaneState(initialPath) {
  return {
    path: initialPath || '/',
    files: [],
    filteredFiles: [],
    renderedCount: 0,
    selected: new Set(),
    viewMode: 'list', // 'list' | 'grid'
    sortField: 'name',
    sortAsc: true,
    secondarySortField: 'size',
    secondarySortAsc: true,
    search: ''
  };
}

const searchTimers = { 1: null, 2: null };
const dragDepth = { 1: 0, 2: 0 };
const loadMoreObservers = { 1: null, 2: null };

const uploadState = {
  active: false,
  cancelled: false,
  xhr: null,
  dismissTimer: null
};

// ============================================================
// Theme Management
// ============================================================
function initTheme() {
  const raw = localStorage.getItem('wfs_theme') || 'dark';
  const normalized = (raw === 'light' || raw === 'theme-light') ? 'light' : 'dark';
  applyWebTheme(normalized);
}

function toggleTheme() {
  const isLight = document.body.classList.contains('theme-light');
  const next = isLight ? 'dark' : 'light';
  localStorage.setItem('wfs_theme', next);
  applyWebTheme(next);
}

function applyWebTheme(theme) {
  document.documentElement.setAttribute('data-theme', theme);
  document.body.classList.remove('theme-dark', 'theme-light');
  document.body.classList.add(theme === 'light' ? 'theme-light' : 'theme-dark');

  const iconUse = document.querySelector('#themeIcon use');
  if (iconUse) {
    iconUse.setAttribute('href', theme === 'light' ? '#ic-moon' : '#ic-sun');
  }
}

// ============================================================
// Language (English / বাংলা)
// ============================================================
const I18N = {
  en: {
    readOnly: 'Read-Only',
    uploadOnly: 'Upload-Only',
    dualPane: 'Dual Pane',
    langToggle: 'BN',
    dropboxTitle: 'File Drop Box',
    dropboxSubtitle: 'Upload files directly to this device. Browsing and downloading are turned off.',
    dropboxDropTitle: 'Drop files here or click to select',
    dropboxLimitDefault: 'Uploaded files are saved to the device root folder.',
    dropboxNoteLabel: 'Quick Text Note (Optional)',
    dropboxNotePlaceholder: 'Send a link or short message to the device...',
    dropboxSendNote: 'Send Note',
    pdfTitle: 'PDF Preview',
    download: 'Download',
    clipboardTitle: 'Shared Clipboard',
    clipboardDesc: 'Share links, notes, or text snippets between this browser and the Android device.',
    clipboardPlaceholder: 'Paste or type text here...',
    clipboardCopy: 'Copy',
    clipboardClear: 'Clear',
    clipboardSave: 'Send / Save',
    searchPlaceholder: 'Filter files... (/)',
    authUnlock: 'Unlock Explorer',
    authPlaceholder: 'Enter PIN code...'
  },
  bn: {
    readOnly: 'শুধু পড়া',
    uploadOnly: 'শুধু আপলোড',
    dualPane: 'ডুয়াল প্যান',
    langToggle: 'EN',
    dropboxTitle: 'ফাইল ড্রপ বক্স',
    dropboxSubtitle: 'সরাসরি এই ডিভাইসে ফাইল আপলোড করুন। ব্রাউজিং ও ডাউনলোড বন্ধ আছে।',
    dropboxDropTitle: 'এখানে ফাইল ছাড়ুন বা সিলেক্ট করতে ক্লিক করুন',
    dropboxLimitDefault: 'আপলোড করা ফাইল ডিভাইসের রুট ফোল্ডারে সেভ হবে।',
    dropboxNoteLabel: 'কুইক টেক্সট নোট (ঐচ্ছিক)',
    dropboxNotePlaceholder: 'ডিভাইসে লিংক বা সংক্ষিপ্ত বার্তা পাঠান...',
    dropboxSendNote: 'নোট পাঠান',
    pdfTitle: 'PDF প্রিভিউ',
    download: 'ডাউনলোড',
    clipboardTitle: 'শেয়ার্ড ক্লিপবোর্ড',
    clipboardDesc: 'এই ব্রাউজার এবং অ্যান্ড্রয়েড ডিভাইসের মধ্যে লিংক, নোট বা টেক্সট শেয়ার করুন।',
    clipboardPlaceholder: 'এখানে টেক্সট পেস্ট বা লিখুন...',
    clipboardCopy: 'কপি',
    clipboardClear: 'মুছুন',
    clipboardSave: 'পাঠান / সেভ',
    searchPlaceholder: 'ফাইল খুঁজুন... (/)',
    authUnlock: 'আনলক করুন',
    authPlaceholder: 'PIN কোড লিখুন...'
  }
};

function initLanguage() {
  const saved = localStorage.getItem('wfs_lang');
  if (saved === 'bn' || saved === 'en') {
    state.language = saved;
  }
  applyLanguage(state.language);
}

function toggleLanguage() {
  const next = state.language === 'bn' ? 'en' : 'bn';
  localStorage.setItem('wfs_lang', next);
  applyLanguage(next);
}

function applyLanguage(lang) {
  const normalized = lang === 'bn' ? 'bn' : 'en';
  state.language = normalized;
  document.documentElement.setAttribute('lang', normalized);
  const t = I18N[normalized];
  const setText = (id, value) => {
    const el = document.getElementById(id);
    if (el && value !== undefined) el.textContent = value;
  };
  const setPlaceholder = (id, value) => {
    const el = document.getElementById(id);
    if (el && value !== undefined) el.placeholder = value;
  };
  setText('readOnlyBadgeLabel', t.readOnly);
  setText('uploadOnlyBadgeLabel', t.uploadOnly);
  setText('dualPaneLabel', t.dualPane);
  setText('langToggleLabel', t.langToggle);
  setText('dropboxTitle', t.dropboxTitle);
  setText('dropboxSubtitle', t.dropboxSubtitle);
  setText('dropboxDropTitle', t.dropboxDropTitle);
  setText('dropboxNoteLabel', t.dropboxNoteLabel);
  setPlaceholder('dropboxNoteInput', t.dropboxNotePlaceholder);
  setText('btnDropboxSendNote', t.dropboxSendNote);
  setText('pdfDownloadLabel', t.download);
  setText('clipboardModalTitle', t.clipboardTitle);
  setText('clipboardModalDesc', t.clipboardDesc);
  setPlaceholder('clipboardTextarea', t.clipboardPlaceholder);
  setText('btnClipboardCopy', t.clipboardCopy);
  setText('btnClipboardClear', t.clipboardClear);
  setText('btnClipboardSave', t.clipboardSave);
  setPlaceholder('search1', t.searchPlaceholder);
  setPlaceholder('search2', t.searchPlaceholder);
  setPlaceholder('authPinInput', t.authPlaceholder);
  const submitPinBtn = document.getElementById('btnSubmitPin');
  if (submitPinBtn && !submitPinBtn.disabled) submitPinBtn.textContent = t.authUnlock;
  updateDropboxLimitHint();
}

function updateDropboxLimitHint() {
  const el = document.getElementById('dropboxLimitHint');
  if (!el) return;
  const t = I18N[state.language === 'bn' ? 'bn' : 'en'];
  if (state.maxUploadBytes > 0) {
    const limit = formatFileSize(state.maxUploadBytes);
    el.textContent = state.language === 'bn'
      ? `সর্বোচ্চ ফাইল সাইজ: ${limit} · রুট ফোল্ডারে সেভ হবে।`
      : `Max file size: ${limit} · Saved to the device root folder.`;
  } else {
    el.textContent = t.dropboxLimitDefault;
  }
}

// ============================================================
// Sort & View Preferences
// ============================================================
function initSortPreferences() {
  [1, 2].forEach(id => {
    try {
      const saved = localStorage.getItem(`wfs_sort_${id}`);
      if (saved) {
        const parsed = JSON.parse(saved);
        state[`pane${id}`].sortField = parsed.field || 'name';
        state[`pane${id}`].sortAsc = parsed.asc !== false;
      }
    } catch (e) {
      console.warn('Failed to load sort prefs', e);
    }
    updateSortIndicators(id);
  });
}

function saveSortPreference(paneId) {
  try {
    const pane = state[`pane${paneId}`];
    localStorage.setItem(`wfs_sort_${paneId}`, JSON.stringify({
      field: pane.sortField,
      asc: pane.sortAsc
    }));
  } catch (e) {
    console.warn('Failed to save sort prefs', e);
  }
}

// ============================================================
// Active Pane & Dual Pane Management
// ============================================================
function setActivePane(paneId) {
  if (state.activePaneId === paneId) return;
  state.activePaneId = paneId;
  updatePaneFocusStyles();
  updateMobileBottomBar();
}

function updatePaneFocusStyles() {
  const p1 = document.getElementById('pane1');
  const p2 = document.getElementById('pane2');
  if (p1) p1.classList.toggle('pane-focused', state.activePaneId === 1);
  if (p2) p2.classList.toggle('pane-focused', state.activePaneId === 2);
}

function toggleDualPane() {
  state.isDualPane = !state.isDualPane;
  const container = document.getElementById('panesContainer');
  const pane2 = document.getElementById('pane2');
  const btn = document.getElementById('btnDualPane');
  const copyBtn1 = document.getElementById('btnBatchCopy1');
  const moveBtn1 = document.getElementById('btnBatchMove1');
  const copyBtn2 = document.getElementById('btnBatchCopy2');
  const moveBtn2 = document.getElementById('btnBatchMove2');
  const mobileSwitcher = document.getElementById('mobilePaneSwitcher');

  if (state.isDualPane) {
    if (container) container.classList.add('dual-mode');
    if (pane2) pane2.style.display = 'flex';
    if (btn) btn.classList.add('active');
    if (copyBtn1) copyBtn1.style.display = 'inline-flex';
    if (moveBtn1) moveBtn1.style.display = 'inline-flex';
    if (copyBtn2) copyBtn2.style.display = 'inline-flex';
    if (moveBtn2) moveBtn2.style.display = 'inline-flex';
    if (mobileSwitcher) mobileSwitcher.classList.add('visible');

    switchMobilePane(1);

    if (state.pane2.files.length === 0) {
      loadDirectory(2, state.pane2.path || state.pane1.path || '/');
    }
  } else {
    if (container) container.classList.remove('dual-mode');
    if (pane2) pane2.style.display = 'none';
    if (btn) btn.classList.remove('active');
    if (copyBtn1) copyBtn1.style.display = 'none';
    if (moveBtn1) moveBtn1.style.display = 'none';
    if (copyBtn2) copyBtn2.style.display = 'none';
    if (moveBtn2) moveBtn2.style.display = 'none';
    if (mobileSwitcher) mobileSwitcher.classList.remove('visible');
    const pane1El = document.getElementById('pane1');
    if (pane1El) pane1El.classList.remove('mobile-active');
    state.activePaneId = 1;
  }

  updatePaneFocusStyles();
  updateMobileBottomBar();
}

// Mobile Sidebar & Pane Switching
function toggleMobileSidebar() {
  const sidebar = document.getElementById('treeSidebar');
  const overlay = document.getElementById('sidebarOverlay');
  if (sidebar) sidebar.classList.toggle('open');
  if (overlay) overlay.classList.toggle('active');
}

function closeMobileSidebar() {
  const sidebar = document.getElementById('treeSidebar');
  const overlay = document.getElementById('sidebarOverlay');
  if (sidebar) sidebar.classList.remove('open');
  if (overlay) overlay.classList.remove('active');
}

function switchMobilePane(paneId) {
  state.activePaneId = paneId;
  const p1 = document.getElementById('pane1');
  const p2 = document.getElementById('pane2');
  const tab1 = document.getElementById('tabPane1');
  const tab2 = document.getElementById('tabPane2');

  if (paneId === 1) {
    if (p1) p1.classList.add('mobile-active');
    if (p2) p2.classList.remove('mobile-active');
    if (tab1) tab1.classList.add('active');
    if (tab2) tab2.classList.remove('active');
  } else {
    if (p1) p1.classList.remove('mobile-active');
    if (p2) p2.classList.add('mobile-active');
    if (tab1) tab1.classList.remove('active');
    if (tab2) tab2.classList.add('active');
  }
  updatePaneFocusStyles();
  updateMobileBottomBar();
}

function updateMobileBottomBar() {
  const pane = state[`pane${state.activePaneId}`];
  if (!pane) return;

  const defaultBar = document.getElementById('mobileBarDefault');
  const selBar = document.getElementById('mobileBarSelection');
  const selCount = document.getElementById('mobileSelCount');
  const btnUp = document.getElementById('mobileBtnUp');
  const viewIcon = document.querySelector('#mobileViewIcon use');
  const viewLabel = document.getElementById('mobileViewLabel');
  const btnCopy = document.getElementById('mobileBtnCopy');
  const btnMove = document.getElementById('mobileBtnMove');

  const hasSelection = pane.selected.size > 0;
  if (defaultBar) defaultBar.style.display = hasSelection ? 'none' : 'flex';
  if (selBar) selBar.style.display = hasSelection ? 'flex' : 'none';
  if (selCount) selCount.textContent = String(pane.selected.size);

  if (btnUp) {
    btnUp.disabled = !pane.path || pane.path === '/';
  }

  if (viewIcon) {
    viewIcon.setAttribute('href', pane.viewMode === 'grid' ? '#ic-list' : '#ic-grid');
  }
  if (viewLabel) {
    viewLabel.textContent = pane.viewMode === 'grid' ? 'List' : 'Grid';
  }

  const showCrossPane = state.isDualPane && !state.readOnlyMode;
  if (btnCopy) btnCopy.style.display = showCrossPane ? 'flex' : 'none';
  if (btnMove) btnMove.style.display = showCrossPane ? 'flex' : 'none';
}

// ============================================================
// Event Listeners, Keyboard Shortcuts & Touch Swipe
// ============================================================
function setupEventListeners() {
  const btnDualPane = document.getElementById('btnDualPane');
  if (btnDualPane) btnDualPane.addEventListener('click', toggleDualPane);

  const btnThemeToggle = document.getElementById('btnThemeToggle');
  if (btnThemeToggle) btnThemeToggle.addEventListener('click', toggleTheme);

  const btnServerInfo = document.getElementById('btnServerInfo');
  if (btnServerInfo) btnServerInfo.addEventListener('click', showServerInfoModal);

  const btnRefreshTree = document.getElementById('btnRefreshTree');
  if (btnRefreshTree) btnRefreshTree.addEventListener('click', () => loadDirectoryTree('/'));

  // Quick Locations
  document.querySelectorAll('.quick-link').forEach(link => {
    link.addEventListener('click', () => {
      document.querySelectorAll('.quick-link').forEach(l => l.classList.remove('active'));
      link.classList.add('active');
      const targetPath = link.getAttribute('data-path') || '/';
      loadDirectory(state.activePaneId, targetPath);
      closeMobileSidebar();
    });
  });

  // Debounced Search Inputs
  [1, 2].forEach(paneId => {
    const searchInput = document.getElementById(`search${paneId}`);
    const searchBox = document.getElementById(`searchBox${paneId}`);
    if (searchInput) {
      searchInput.addEventListener('input', (e) => {
        const val = e.target.value;
        if (searchBox) searchBox.classList.toggle('has-query', val.length > 0);
        clearTimeout(searchTimers[paneId]);
        searchTimers[paneId] = setTimeout(() => {
          state[`pane${paneId}`].search = val.trim().toLowerCase();
          renderFiles(paneId);
        }, SEARCH_DEBOUNCE_MS);
      });
      searchInput.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') {
          e.stopPropagation();
          clearSearch(paneId);
          searchInput.blur();
        }
      });
    }
  });

  // PIN Input Enter key
  const pinInput = document.getElementById('authPinInput');
  if (pinInput) {
    pinInput.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') submitPinLogin();
    });
  }

  // Input Modal Enter/Escape
  const inputModalField = document.getElementById('inputModalField');
  if (inputModalField) {
    inputModalField.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') confirmInputModal();
      if (e.key === 'Escape') closeInputModal();
    });
  }

  // Text Editor live stats + Ctrl+S save
  const textEditor = document.getElementById('textEditorContent');
  if (textEditor) {
    textEditor.addEventListener('input', updateTextEditorStats);
    textEditor.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
        e.preventDefault();
        if (!state.readOnlyMode) saveTextFile();
      }
    });
  }

  setupInfiniteScrollObservers();
  setupLightboxTouch();
  setupGlobalKeyboardShortcuts();
}

function setupInfiniteScrollObservers() {
  if (typeof IntersectionObserver === 'undefined') return;
  [1, 2].forEach(paneId => {
    const root = document.getElementById(`fileListContainer${paneId}`);
    const sentinel = document.getElementById(`loadMoreBar${paneId}`);
    if (!root || !sentinel) return;
    loadMoreObservers[paneId] = new IntersectionObserver((entries) => {
      entries.forEach(entry => {
        if (entry.isIntersecting) {
          const pane = state[`pane${paneId}`];
          if (pane.renderedCount < pane.filteredFiles.length) {
            renderNextBatch(paneId, false);
          }
        }
      });
    }, { root, rootMargin: '220px' });
    loadMoreObservers[paneId].observe(sentinel);
  });
}

function setupLightboxTouch() {
  const viewer = document.getElementById('imageViewerArea');
  if (!viewer) return;

  let startX = 0;
  let startY = 0;
  let tracking = false;

  viewer.addEventListener('touchstart', (e) => {
    if (e.touches.length !== 1) return;
    startX = e.touches[0].clientX;
    startY = e.touches[0].clientY;
    tracking = true;
  }, { passive: true });

  viewer.addEventListener('touchend', (e) => {
    if (!tracking || e.changedTouches.length !== 1) return;
    tracking = false;
    const dx = e.changedTouches[0].clientX - startX;
    const dy = e.changedTouches[0].clientY - startY;
    if (Math.abs(dx) > 48 && Math.abs(dx) > Math.abs(dy) * 1.2) {
      navigateLightbox(dx < 0 ? 1 : -1);
    }
  }, { passive: true });
}

function isAnyModalOpen() {
  const ids = ['videoModal', 'imageModal', 'pdfModal', 'clipboardModal', 'textEditorModal', 'inputModal', 'infoModal', 'authModal'];
  return ids.some(id => {
    const el = document.getElementById(id);
    return el && el.classList.contains('active');
  });
}

function setupGlobalKeyboardShortcuts() {
  window.addEventListener('keydown', (e) => {
    const imageModal = document.getElementById('imageModal');
    const isImageOpen = imageModal && imageModal.classList.contains('active');

    // Lightbox navigation arrows
    if (isImageOpen) {
      if (e.key === 'ArrowLeft') {
        e.preventDefault();
        navigateLightbox(-1);
        return;
      }
      if (e.key === 'ArrowRight') {
        e.preventDefault();
        navigateLightbox(1);
        return;
      }
    }

    // Escape closes modals, drawer, or selection
    if (e.key === 'Escape') {
      const authModal = document.getElementById('authModal');
      if (authModal && authModal.classList.contains('active')) return;

      if (isAnyModalOpen()) {
        closeImageModal();
        closeVideoModal();
        closePdfModal();
        closeClipboardModal();
        closeTextEditorModal();
        closeInfoModal();
        closeInputModal();
        return;
      }

      const sidebar = document.getElementById('treeSidebar');
      if (sidebar && sidebar.classList.contains('open')) {
        closeMobileSidebar();
        return;
      }

      const pane = state[`pane${state.activePaneId}`];
      if (pane && pane.selected.size > 0) {
        clearSelection(state.activePaneId);
        return;
      }
      if (pane && pane.search) {
        clearSearch(state.activePaneId);
      }
      return;
    }

    // Ignore shortcuts when typing in input/textarea or when a modal is active
    const tag = (document.activeElement && document.activeElement.tagName || '').toLowerCase();
    const isTyping = tag === 'input' || tag === 'textarea' || (document.activeElement && document.activeElement.isContentEditable);
    if (isTyping || isAnyModalOpen()) return;

    // '/' or Ctrl+K -> focus search
    if (e.key === '/' || ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k')) {
      e.preventDefault();
      const input = document.getElementById(`search${state.activePaneId}`);
      if (input) {
        input.focus();
        input.select();
      }
      return;
    }

    // Backspace -> parent directory
    if (e.key === 'Backspace') {
      e.preventDefault();
      navigateUp(state.activePaneId);
      return;
    }

    // Ctrl+A -> select all visible files in active pane
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'a') {
      e.preventDefault();
      const selectAllEl = document.getElementById(`selectAll${state.activePaneId}`);
      if (selectAllEl) {
        selectAllEl.checked = true;
        toggleSelectAll(selectAllEl, state.activePaneId);
      }
    }
  });
}

// ============================================================
// Bootstrap & Initialization
// ============================================================
function fetchFiles(path = '/') {
  return loadDirectory(1, path || currentPath || '/');
}

let appInitialized = false;

function bootstrapApp() {
  if (appInitialized) return;
  appInitialized = true;

  initTheme();
  initLanguage();
  initSortPreferences();
  setupEventListeners();
  updatePaneFocusStyles();
  updateMobileBottomBar();

  initAppContent();
}

if (document.readyState === 'loading') {
  document.addEventListener('DOMContentLoaded', bootstrapApp);
} else {
  bootstrapApp();
}
window.addEventListener('load', bootstrapApp);

async function initAppContent() {
  showSkeleton(1, 'Connecting to file server...');

  try {
    const authOk = await checkAuthStatus();
    if (!authOk) {
      hideSkeleton(1);
      return;
    }
  } catch (e) {
    console.warn('Auth check skipped / fallback:', e);
  }

  if (state.uploadOnlyMode) {
    hideSkeleton(1);
    loadStorageInfo();
    return;
  }

  loadDirectory(1, '/', 0);
  loadStorageInfo();
  loadDirectoryTree('/');
}

// ============================================================
// Authentication & API Layer (HttpOnly SameSite=Strict Cookies)
// ============================================================
let lockoutTimer = null;

async function checkAuthStatus() {
  try {
    const res = await fetch('/api/auth/status', {
      credentials: 'same-origin',
      headers: getAuthHeaders()
    });
    if (!res.ok) {
      showAuthModal();
      return false;
    }
    const data = await res.json();
    state.requirePin = Boolean(data.requirePin);
    applyServerCapabilities({
      readOnlyMode: Boolean(data.readOnlyMode),
      uploadOnlyMode: Boolean(data.uploadOnlyMode),
      requirePin: Boolean(data.requirePin),
      language: data.language,
      maxUploadBytes: state.maxUploadBytes
    });
    if (data.requirePin && !data.authenticated) {
      showAuthModal();
      return false;
    }
    return true;
  } catch (e) {
    return true;
  }
}

function showAuthModal() {
  const modal = document.getElementById('authModal');
  if (modal) modal.classList.add('active');
  const input = document.getElementById('authPinInput');
  if (input) {
    input.value = '';
    setTimeout(() => input.focus(), 180);
  }
}

function startLockoutCountdown(seconds) {
  const errorMsg = document.getElementById('authErrorMsg');
  const btn = document.getElementById('btnSubmitPin');
  clearInterval(lockoutTimer);
  let remaining = Math.max(1, Math.ceil(Number(seconds) || 30));
  const updateUi = () => {
    if (errorMsg) {
      errorMsg.textContent = state.language === 'bn'
        ? `অনেকবার ভুল চেষ্টা। ${remaining} সেকেন্ড পর আবার চেষ্টা করুন।`
        : `Too many failed attempts. Try again in ${remaining}s.`;
      errorMsg.style.display = 'block';
    }
    if (btn) {
      btn.disabled = true;
      btn.textContent = `${remaining}s`;
    }
  };
  updateUi();
  lockoutTimer = setInterval(() => {
    remaining -= 1;
    if (remaining <= 0) {
      clearInterval(lockoutTimer);
      lockoutTimer = null;
      if (btn) {
        btn.disabled = false;
        btn.textContent = I18N[state.language === 'bn' ? 'bn' : 'en'].authUnlock;
      }
      if (errorMsg) errorMsg.style.display = 'none';
    } else {
      updateUi();
    }
  }, 1000);
}

async function submitPinLogin() {
  const input = document.getElementById('authPinInput');
  const errorMsg = document.getElementById('authErrorMsg');
  const btn = document.getElementById('btnSubmitPin');
  const pin = input ? input.value.trim() : '';

  if (!pin || (btn && btn.disabled)) return;

  if (btn) btn.textContent = 'Verifying...';
  if (errorMsg) errorMsg.style.display = 'none';

  try {
    const res = await fetch('/api/auth/login', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pin })
    });

    const data = await res.json().catch(() => ({}));
    if (res.status === 429) {
      startLockoutCountdown(data.retryAfterSeconds || 30);
      return;
    }

    if (res.ok && data.success) {
      clearInterval(lockoutTimer);
      lockoutTimer = null;
      const modal = document.getElementById('authModal');
      if (modal) modal.classList.remove('active');
      applyServerCapabilities({
        readOnlyMode: Boolean(data.readOnlyMode),
        uploadOnlyMode: Boolean(data.uploadOnlyMode),
        requirePin: true,
        language: data.language,
        maxUploadBytes: state.maxUploadBytes
      });
      showToast(state.language === 'bn' ? 'PIN যাচাই সফল' : 'PIN verified');
      initAppContent();
    } else if (errorMsg) {
      errorMsg.textContent = data.error || (state.language === 'bn'
        ? 'ভুল PIN কোড। আবার চেষ্টা করুন।'
        : 'Invalid PIN code. Please try again.');
      errorMsg.style.display = 'block';
    }
  } catch (err) {
    if (errorMsg) {
      errorMsg.textContent = `Connection error: ${err.message}`;
      errorMsg.style.display = 'block';
    }
  } finally {
    if (btn && !btn.disabled) {
      btn.textContent = I18N[state.language === 'bn' ? 'bn' : 'en'].authUnlock;
    }
  }
}

async function logoutSession() {
  try {
    await fetch('/api/auth/logout', {
      method: 'POST',
      credentials: 'same-origin',
      headers: getAuthHeaders()
    });
  } catch (e) {
    console.warn('Logout request warning:', e);
  }
  closePdfModal();
  closeClipboardModal();
  closeImageModal();
  closeVideoModal();
  closeTextEditorModal();
  closeInfoModal();
  showToast(state.language === 'bn' ? 'সাইন আউট হয়েছে' : 'Signed out');
  showAuthModal();
}

function getAuthHeaders() {
  return { 'Content-Type': 'application/json' };
}

function getAuthParam() {
  return '';
}

async function handleAuthError(res) {
  if (res.status === 401) {
    showAuthModal();
  }
}

async function apiGet(endpoint) {
  const res = await fetch(endpoint, {
    credentials: 'same-origin',
    headers: getAuthHeaders()
  });
  if (res.status === 401) await handleAuthError(res);
  if (!res.ok) {
    const errorText = await res.text();
    throw new Error(errorText || `HTTP ${res.status}`);
  }
  return res.json();
}

async function apiPost(endpoint, body) {
  const res = await fetch(endpoint, {
    method: 'POST',
    credentials: 'same-origin',
    headers: getAuthHeaders(),
    body: JSON.stringify(body)
  });
  if (res.status === 401) await handleAuthError(res);
  if (!res.ok) {
    const errorText = await res.text();
    throw new Error(errorText || `HTTP ${res.status}`);
  }
  return res.json();
}

// ============================================================
// Skeleton Loader Helpers
// ============================================================
function showSkeleton(paneId, message) {
  const pane = state[`pane${paneId}`];
  const loadingBox = document.getElementById(`loadingBox${paneId}`);
  const loadingText = document.getElementById(`loadingText${paneId}`);
  const skeletonRows = document.getElementById(`skeletonRows${paneId}`);
  const table = document.getElementById(`fileTable${paneId}`);
  const grid = document.getElementById(`fileGrid${paneId}`);
  const emptyBox = document.getElementById(`emptyBox${paneId}`);
  const loadMoreBar = document.getElementById(`loadMoreBar${paneId}`);

  if (table) table.style.display = 'none';
  if (grid) grid.style.display = 'none';
  if (emptyBox) emptyBox.style.display = 'none';
  if (loadMoreBar) loadMoreBar.style.display = 'none';

  if (loadingText) loadingText.textContent = message || 'Reading storage contents...';

  if (skeletonRows) {
    if (pane && pane.viewMode === 'grid') {
      skeletonRows.className = 'skeleton-list grid-mode';
      let cards = '';
      for (let i = 0; i < 10; i++) {
        cards += `<div class="skeleton-card"><div class="sk-shimmer sk-thumb"></div><div class="sk-shimmer sk-line"></div></div>`;
      }
      skeletonRows.innerHTML = cards;
    } else {
      skeletonRows.className = 'skeleton-list';
      let rows = '';
      const widths = [52, 38, 64, 44, 58, 34, 60, 48];
      for (let i = 0; i < widths.length; i++) {
        rows += `
          <div class="skeleton-row">
            <div class="sk-shimmer sk-icon"></div>
            <div class="sk-shimmer sk-name" style="max-width:${widths[i]}%"></div>
            <div class="sk-shimmer sk-meta"></div>
          </div>`;
      }
      skeletonRows.innerHTML = rows;
    }
  }

  if (loadingBox) loadingBox.style.display = 'flex';
}

function hideSkeleton(paneId) {
  const pane = state[`pane${paneId}`];
  const loadingBox = document.getElementById(`loadingBox${paneId}`);
  const table = document.getElementById(`fileTable${paneId}`);
  const grid = document.getElementById(`fileGrid${paneId}`);

  if (loadingBox) loadingBox.style.display = 'none';
  if (pane && pane.viewMode === 'grid') {
    if (table) table.style.display = 'none';
    if (grid) grid.style.display = 'grid';
  } else {
    if (table) table.style.display = 'table';
    if (grid) grid.style.display = 'none';
  }
}

// ============================================================
// Directory Navigation & Loading
// ============================================================
function navigateUp(paneId) {
  const pane = state[`pane${paneId}`];
  if (!pane || !pane.path || pane.path === '/') return;
  const parts = pane.path.split('/').filter(Boolean);
  parts.pop();
  const parentPath = parts.length === 0 ? '/' : '/' + parts.join('/');
  loadDirectory(paneId, parentPath);
}

function updateNavControls(paneId) {
  const pane = state[`pane${paneId}`];
  const btnUp = document.getElementById(`btnUp${paneId}`);
  if (btnUp) btnUp.disabled = !pane.path || pane.path === '/';
  updateQuickLinkHighlight(pane.path);
  if (paneId === state.activePaneId) updateMobileBottomBar();
}

function updateQuickLinkHighlight(path) {
  const normalized = path || '/';
  document.querySelectorAll('.quick-link').forEach(link => {
    const linkPath = link.getAttribute('data-path') || '/';
    link.classList.toggle('active', linkPath === normalized);
  });
}

async function loadDirectory(paneId, path, retryCount = 0) {
  const pane = state[`pane${paneId}`];
  pane.path = path || '/';
  if (paneId === 1) currentPath = pane.path;
  pane.selected.clear();
  updateBatchBar(paneId);
  updateNavControls(paneId);

  const emptyBox = document.getElementById(`emptyBox${paneId}`);
  const fileTbody = document.getElementById(`fileTbody${paneId}`);
  const fileGrid = document.getElementById(`fileGrid${paneId}`);
  const selectAllEl = document.getElementById(`selectAll${paneId}`);
  if (selectAllEl) {
    selectAllEl.checked = false;
    selectAllEl.indeterminate = false;
  }

  const loadingMsg = retryCount > 0
    ? `Connecting to file server (attempt ${retryCount + 1})...`
    : 'Reading storage contents...';
  showSkeleton(paneId, loadingMsg);

  if (retryCount === 0) {
    if (fileTbody) fileTbody.innerHTML = '';
    if (fileGrid) fileGrid.innerHTML = '';
  }

  renderBreadcrumbs(paneId, pane.path);

  try {
    const data = await apiGet(`/api/fs/list?path=${encodeURIComponent(pane.path)}`);
    pane.files = data.files || [];
    if (typeof data.readOnlyMode === 'boolean') {
      applyServerCapabilities({
        readOnlyMode: data.readOnlyMode,
        uploadOnlyMode: state.uploadOnlyMode,
        requirePin: state.requirePin,
        maxUploadBytes: state.maxUploadBytes
      });
    }
    hideSkeleton(paneId);

    // Scroll back to top on new directory
    const scrollContainer = document.getElementById(`fileListContainer${paneId}`);
    if (scrollContainer) scrollContainer.scrollTop = 0;

    renderFiles(paneId);
  } catch (err) {
    if (err.message && err.message.includes('401')) {
      hideSkeleton(paneId);
      return;
    }

    const maxRetries = 3;
    if (retryCount < maxRetries) {
      const delay = Math.min(600 * Math.pow(1.5, retryCount), 2000);
      setTimeout(() => loadDirectory(paneId, path, retryCount + 1), delay);
      return;
    }

    hideSkeleton(paneId);
    const table = document.getElementById(`fileTable${paneId}`);
    const grid = document.getElementById(`fileGrid${paneId}`);
    if (table) table.style.display = 'none';
    if (grid) grid.style.display = 'none';

    if (emptyBox) {
      emptyBox.style.display = 'flex';
      emptyBox.innerHTML = `
        <div class="empty-icon-wrap is-error">
          <svg class="svg-icon" width="26" height="26"><use href="#ic-alert"/></svg>
        </div>
        <strong>Could not connect to file server</strong>
        <small style="color:var(--accent-danger); max-width:340px;">${escapeHtml(err.message)}</small>
        <button class="btn-primary" onclick="loadDirectory(${paneId}, '${escapeJs(pane.path)}', 0)">Retry Connection</button>
      `;
    }
    updateStatusBar(paneId);
    showToast(`Error loading directory: ${err.message}`, true);
  }
}

// ============================================================
// Sorting & Progressive Batched Rendering
// ============================================================
function compareFileField(a, b, field) {
  switch (field) {
    case 'name':
      return a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' });
    case 'size':
      return (a.size || 0) - (b.size || 0);
    case 'modified':
      return (a.modified || 0) - (b.modified || 0);
    case 'type': {
      const extA = a.isDir ? '' : getExtension(a.name).toLowerCase();
      const extB = b.isDir ? '' : getExtension(b.name).toLowerCase();
      return extA.localeCompare(extB, undefined, { sensitivity: 'base' });
    }
    default:
      return 0;
  }
}

function sortFileComparator(a, b, pane) {
  if (a.isDir && !b.isDir) return -1;
  if (!a.isDir && b.isDir) return 1;

  const primaryField = pane.sortField || 'name';
  const primaryAsc = pane.sortAsc !== false;
  const primaryDiff = compareFileField(a, b, primaryField);
  if (primaryDiff !== 0) return primaryAsc ? primaryDiff : -primaryDiff;

  const secondaryField = pane.secondarySortField || (primaryField === 'name' ? 'size' : 'name');
  const secondaryAsc = pane.secondarySortAsc !== false;
  const secondaryDiff = compareFileField(a, b, secondaryField);
  if (secondaryDiff !== 0) return secondaryAsc ? secondaryDiff : -secondaryDiff;

  return a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' });
}

function renderFiles(paneId) {
  const pane = state[`pane${paneId}`];
  const fileTbody = document.getElementById(`fileTbody${paneId}`);
  const fileGrid = document.getElementById(`fileGrid${paneId}`);
  const table = document.getElementById(`fileTable${paneId}`);
  const emptyBox = document.getElementById(`emptyBox${paneId}`);
  const loadMoreBar = document.getElementById(`loadMoreBar${paneId}`);

  const filtered = pane.files.filter(f => {
    if (!pane.search) return true;
    return f.name.toLowerCase().includes(pane.search);
  });

  filtered.sort((a, b) => sortFileComparator(a, b, pane));
  pane.filteredFiles = filtered;
  pane.renderedCount = 0;

  if (fileTbody) fileTbody.innerHTML = '';
  if (fileGrid) fileGrid.innerHTML = '';

  if (filtered.length === 0) {
    if (table) table.style.display = 'none';
    if (fileGrid) fileGrid.style.display = 'none';
    if (loadMoreBar) loadMoreBar.style.display = 'none';
    if (emptyBox) {
      emptyBox.style.display = 'flex';
      if (pane.search) {
        emptyBox.innerHTML = `
          <div class="empty-icon-wrap">
            <svg class="svg-icon" width="24" height="24"><use href="#ic-search"/></svg>
          </div>
          <strong>No matching files</strong>
          <small>No items match "${escapeHtml(pane.search)}"</small>
          <button class="btn-secondary" onclick="clearSearch(${paneId})">Clear Filter</button>
        `;
      } else {
        emptyBox.innerHTML = `
          <div class="empty-icon-wrap">
            <svg class="svg-icon" width="24" height="24"><use href="#ic-folder-open"/></svg>
          </div>
          <strong>This folder is empty</strong>
          <small>${state.readOnlyMode ? 'Read-only mode is active' : 'Drop files here or use Upload to add files'}</small>
        `;
      }
    }
    updateStatusBar(paneId);
    syncSelectAllCheckbox(paneId);
    return;
  }

  if (emptyBox) emptyBox.style.display = 'none';
  if (pane.viewMode === 'grid') {
    if (table) table.style.display = 'none';
    if (fileGrid) fileGrid.style.display = 'grid';
  } else {
    if (table) table.style.display = 'table';
    if (fileGrid) fileGrid.style.display = 'none';
  }

  renderNextBatch(paneId, true);
  updateStatusBar(paneId);
  syncSelectAllCheckbox(paneId);
}

function renderNextBatch(paneId, isFirst = false) {
  const pane = state[`pane${paneId}`];
  const total = pane.filteredFiles.length;
  if (pane.renderedCount >= total) {
    updateLoadMoreBar(paneId);
    return;
  }

  const start = pane.renderedCount;
  const count = isFirst ? BATCH_INITIAL : BATCH_STEP;
  const end = Math.min(start + count, total);
  const slice = pane.filteredFiles.slice(start, end);

  if (pane.viewMode === 'list') {
    const fileTbody = document.getElementById(`fileTbody${paneId}`);
    if (fileTbody) {
      let rowsHtml = '';
      for (let i = 0; i < slice.length; i++) {
        rowsHtml += buildListRowHtml(paneId, pane, slice[i]);
      }
      fileTbody.insertAdjacentHTML('beforeend', rowsHtml);
    }
  } else {
    const fileGrid = document.getElementById(`fileGrid${paneId}`);
    if (fileGrid) {
      let gridHtml = '';
      for (let i = 0; i < slice.length; i++) {
        gridHtml += buildGridCardHtml(paneId, pane, slice[i]);
      }
      fileGrid.insertAdjacentHTML('beforeend', gridHtml);
    }
  }

  pane.renderedCount = end;
  updateLoadMoreBar(paneId);
}

function updateLoadMoreBar(paneId) {
  const pane = state[`pane${paneId}`];
  const bar = document.getElementById(`loadMoreBar${paneId}`);
  const btn = document.getElementById(`loadMoreBtn${paneId}`);
  if (!bar || !btn) return;

  const remaining = pane.filteredFiles.length - pane.renderedCount;
  if (remaining > 0) {
    bar.style.display = 'flex';
    btn.textContent = `Load more (${remaining} remaining)`;
  } else {
    bar.style.display = 'none';
  }
}

function buildListRowHtml(paneId, pane, file) {
  const isSelected = pane.selected.has(file.path);
  const badge = getFileBadgeInfo(file);
  const sizeStr = file.isDir ? '—' : formatFileSize(file.size);
  const dateStr = formatDate(file.modified);
  const extPill = (!file.isDir && badge.ext && badge.ext.length <= 5)
    ? `<span class="ext-pill">${escapeHtml(badge.ext)}</span>`
    : '';
  const jsPath = escapeJs(file.path);
  const jsName = escapeJs(file.name);

  return `
    <tr class="${isSelected ? 'selected' : ''}" data-path="${escapeHtml(file.path)}">
      <td class="cell-check">
        <input type="checkbox" ${isSelected ? 'checked' : ''} onchange="toggleFileSelect(${paneId}, '${jsPath}', this.checked)" aria-label="Select ${escapeHtml(file.name)}">
      </td>
      <td>
        <div class="file-row-name" onclick="handleItemClick(${paneId}, '${jsPath}', ${file.isDir})">
          <span class="file-badge ${badge.badgeClass}">
            <svg class="svg-icon" width="16" height="16"><use href="#${badge.iconId}"/></svg>
          </span>
          <span class="file-title" title="${escapeHtml(file.name)}">${escapeHtml(file.name)}</span>
          ${extPill}
        </div>
      </td>
      <td class="cell-size">${sizeStr}</td>
      <td class="cell-date">${dateStr}</td>
      <td>
        <div class="row-actions">
          ${!file.isDir ? `<button class="action-icon-btn" title="Download" aria-label="Download" onclick="downloadFile('${jsPath}')"><svg class="svg-icon" width="15" height="15"><use href="#ic-download"/></svg></button>` : ''}
          ${!state.readOnlyMode ? `<button class="action-icon-btn btn-write-action" title="Rename" aria-label="Rename" onclick="promptRename(${paneId}, '${jsPath}', '${jsName}')"><svg class="svg-icon" width="15" height="15"><use href="#ic-edit"/></svg></button>` : ''}
          ${!state.readOnlyMode ? `<button class="action-icon-btn delete-btn btn-write-action" title="Delete" aria-label="Delete" onclick="deleteSingle(${paneId}, '${jsPath}')"><svg class="svg-icon" width="15" height="15"><use href="#ic-trash"/></svg></button>` : ''}
        </div>
      </td>
    </tr>
  `;
}

function buildGridCardHtml(paneId, pane, file) {
  const isSelected = pane.selected.has(file.path);
  const badge = getFileBadgeInfo(file);
  const isMedia = isImageFile(file.name) || isVideoFile(file.name);
  const thumbUrl = (!file.isDir && isMedia)
    ? `/api/thumbnail?path=${encodeURIComponent(file.path)}${getAuthParam()}`
    : null;
  const jsPath = escapeJs(file.path);

  const visual = thumbUrl
    ? `<img src="${thumbUrl}" class="grid-thumbnail" loading="lazy" alt="${escapeHtml(file.name)}" onerror="this.style.display='none'; this.nextElementSibling.style.display='flex';">
       <div class="grid-icon-box ${badge.badgeClass}" style="display:none;"><svg class="svg-icon" width="26" height="26"><use href="#${badge.iconId}"/></svg></div>`
    : `<div class="grid-icon-box ${badge.badgeClass}"><svg class="svg-icon" width="26" height="26"><use href="#${badge.iconId}"/></svg></div>`;

  return `
    <div class="grid-card ${isSelected ? 'selected' : ''}" data-path="${escapeHtml(file.path)}" onclick="handleItemClick(${paneId}, '${jsPath}', ${file.isDir})">
      <input type="checkbox" class="grid-checkbox" ${isSelected ? 'checked' : ''} onclick="event.stopPropagation()" onchange="toggleFileSelect(${paneId}, '${jsPath}', this.checked)" aria-label="Select ${escapeHtml(file.name)}">
      ${visual}
      <div class="grid-name" title="${escapeHtml(file.name)}">${escapeHtml(file.name)}</div>
      <div class="grid-size">${file.isDir ? 'Folder' : formatFileSize(file.size)}</div>
    </div>
  `;
}

// ============================================================
// Footer Status Bar
// ============================================================
function updateStatusBar(paneId) {
  const pane = state[`pane${paneId}`];
  const summaryEl = document.getElementById(`statusSummary${paneId}`);
  const selEl = document.getElementById(`statusSelection${paneId}`);
  if (!pane || !summaryEl) return;

  let dirCount = 0;
  let fileCount = 0;
  let totalBytes = 0;
  for (let i = 0; i < pane.filteredFiles.length; i++) {
    const f = pane.filteredFiles[i];
    if (f.isDir) {
      dirCount++;
    } else {
      fileCount++;
      totalBytes += (f.size || 0);
    }
  }

  const parts = [];
  if (dirCount > 0) parts.push(`${dirCount} ${dirCount === 1 ? 'folder' : 'folders'}`);
  if (fileCount > 0) parts.push(`${fileCount} ${fileCount === 1 ? 'file' : 'files'}`);
  if (parts.length === 0) parts.push('0 items');
  if (totalBytes > 0) parts.push(formatFileSize(totalBytes));
  if (pane.search) parts.push('filtered');

  summaryEl.textContent = parts.join(' · ');

  if (selEl) {
    if (pane.selected.size > 0) {
      let selBytes = 0;
      for (let i = 0; i < pane.files.length; i++) {
        const f = pane.files[i];
        if (!f.isDir && pane.selected.has(f.path)) {
          selBytes += (f.size || 0);
        }
      }
      selEl.textContent = selBytes > 0
        ? `${pane.selected.size} selected (${formatFileSize(selBytes)})`
        : `${pane.selected.size} selected`;
    } else {
      selEl.textContent = '';
    }
  }
}

// ============================================================
// Breadcrumbs & Sidebar Tree
// ============================================================
function renderBreadcrumbs(paneId, path) {
  const container = document.getElementById(`breadcrumb${paneId}`);
  if (!container) return;

  const parts = (path || '/').split('/').filter(Boolean);
  let html = `
    <span class="crumb-item ${parts.length === 0 ? 'current' : ''}" onclick="loadDirectory(${paneId}, '/')">
      <svg class="svg-icon" width="13" height="13"><use href="#ic-home"/></svg>
      <span>Root</span>
    </span>
  `;

  let accumulated = '';
  parts.forEach((part, idx) => {
    accumulated += '/' + part;
    const isLast = idx === parts.length - 1;
    html += `<span class="crumb-sep"><svg class="svg-icon" width="12" height="12"><use href="#ic-chevron-right"/></svg></span>`;
    if (isLast) {
      html += `<span class="crumb-item current">${escapeHtml(part)}</span>`;
    } else {
      const targetPath = accumulated;
      html += `<span class="crumb-item" onclick="loadDirectory(${paneId}, '${escapeJs(targetPath)}')">${escapeHtml(part)}</span>`;
    }
  });

  container.innerHTML = html;
  container.scrollLeft = container.scrollWidth;
}

async function loadDirectoryTree(rootPath) {
  const container = document.getElementById('treeContainer');
  if (!container) return;

  try {
    const data = await apiGet(`/api/fs/list?path=${encodeURIComponent(rootPath)}`);
    const folders = (data.files || [])
      .filter(f => f.isDir)
      .sort((a, b) => a.name.localeCompare(b.name, undefined, { numeric: true, sensitivity: 'base' }));

    let html = '';
    folders.forEach(f => {
      html += `
        <div class="tree-node" onclick="loadDirectory(state.activePaneId, '${escapeJs(f.path)}'); closeMobileSidebar();">
          <svg class="svg-icon tree-folder-icon" width="15" height="15"><use href="#ic-folder-filled"/></svg>
          <span>${escapeHtml(f.name)}</span>
        </div>
      `;
    });
    container.innerHTML = html || '<div style="color:var(--text-muted);font-size:12px;padding:6px 10px;">No subfolders</div>';
  } catch (err) {
    container.innerHTML = '<div style="color:var(--accent-danger);font-size:12px;padding:6px 10px;">Unable to load tree</div>';
  }
}

// ============================================================
// Item Click & Media Viewers
// ============================================================
function handleItemClick(paneId, path, isDir) {
  setActivePane(paneId);
  if (isDir) {
    loadDirectory(paneId, path);
    return;
  }

  const ext = getExtension(path).toLowerCase();

  if (['mp4', 'mkv', 'webm', 'mov', '3gp', 'avi'].includes(ext)) {
    openVideoModal(path);
    return;
  }
  if (['mp3', 'wav', 'ogg', 'm4a', 'flac', 'aac'].includes(ext)) {
    playAudio(path);
    return;
  }
  if (['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp', 'svg'].includes(ext)) {
    openImageLightbox(paneId, path);
    return;
  }
  if (ext === 'pdf') {
    openPdfModal(path);
    return;
  }
  if (['txt', 'log', 'json', 'xml', 'html', 'css', 'js', 'kt', 'java', 'md', 'sh', 'py', 'yml', 'yaml', 'properties', 'env', 'conf', 'csv', 'ini'].includes(ext)) {
    openTextEditor(path);
    return;
  }

  downloadFile(path);
}

function openVideoModal(path) {
  const modal = document.getElementById('videoModal');
  const player = document.getElementById('globalVideoPlayer');
  const title = document.getElementById('videoModalTitle');

  title.textContent = path.split('/').pop();
  player.src = `/api/fs/download?path=${encodeURIComponent(path)}${getAuthParam()}`;
  modal.classList.add('active');
  player.play().catch(() => {});
}

function closeVideoModal() {
  const modal = document.getElementById('videoModal');
  const player = document.getElementById('globalVideoPlayer');
  if (!modal || !modal.classList.contains('active')) return;
  player.pause();
  player.src = '';
  modal.classList.remove('active');
}

function playAudio(path) {
  const dock = document.getElementById('audioPlayerDock');
  const player = document.getElementById('globalAudioPlayer');
  const title = document.getElementById('audioTrackName');

  title.textContent = path.split('/').pop();
  player.src = `/api/fs/download?path=${encodeURIComponent(path)}${getAuthParam()}`;
  dock.style.display = 'flex';
  player.play().catch(() => {});
}

function closeAudioPlayer() {
  const dock = document.getElementById('audioPlayerDock');
  const player = document.getElementById('globalAudioPlayer');
  player.pause();
  player.src = '';
  dock.style.display = 'none';
}

function openImageLightbox(paneId, filePath) {
  const pane = state[`pane${paneId}`];
  state.lightboxImages = pane.filteredFiles
    .filter(f => !f.isDir && isImageFile(f.name))
    .map(f => f.path);
  state.lightboxIndex = state.lightboxImages.indexOf(filePath);
  if (state.lightboxIndex === -1) {
    state.lightboxImages = [filePath];
    state.lightboxIndex = 0;
  }

  updateLightboxView();
  document.getElementById('imageModal').classList.add('active');
}

function updateLightboxView() {
  if (state.lightboxImages.length === 0) return;
  const path = state.lightboxImages[state.lightboxIndex];
  const filename = path.split('/').pop();
  const url = `/api/fs/download?path=${encodeURIComponent(path)}${getAuthParam()}`;

  document.getElementById('imageModalTitle').textContent = `${filename} (${state.lightboxIndex + 1}/${state.lightboxImages.length})`;
  document.getElementById('lightboxImage').src = url;
  document.getElementById('imageDownloadBtn').href = url;

  const hasMultiple = state.lightboxImages.length > 1;
  document.querySelectorAll('#imageModal .nav-arrow').forEach(btn => {
    btn.style.display = hasMultiple ? 'inline-flex' : 'none';
  });
}

function navigateLightbox(direction) {
  if (state.lightboxImages.length <= 1) return;
  state.lightboxIndex = (state.lightboxIndex + direction + state.lightboxImages.length) % state.lightboxImages.length;
  updateLightboxView();
}

function closeImageModal() {
  const modal = document.getElementById('imageModal');
  if (!modal || !modal.classList.contains('active')) return;
  modal.classList.remove('active');
  document.getElementById('lightboxImage').src = '';
}

// ============================================================
// PDF Preview Modal
// ============================================================
function openPdfModal(path) {
  const modal = document.getElementById('pdfModal');
  const frame = document.getElementById('pdfViewerFrame');
  const title = document.getElementById('pdfModalTitle');
  const dlBtn = document.getElementById('pdfDownloadBtn');
  if (!modal || !frame) {
    downloadFile(path);
    return;
  }
  const url = `/api/fs/download?path=${encodeURIComponent(path)}`;
  const filename = path.split('/').pop() || 'document.pdf';
  if (title) title.textContent = filename;
  if (dlBtn) dlBtn.href = url;
  frame.src = url;
  modal.classList.add('active');
}

function closePdfModal() {
  const modal = document.getElementById('pdfModal');
  const frame = document.getElementById('pdfViewerFrame');
  if (!modal || !modal.classList.contains('active')) return;
  modal.classList.remove('active');
  if (frame) frame.src = 'about:blank';
}

// ============================================================
// Shared Clipboard / Quick Text Drop
// ============================================================
async function openClipboardModal() {
  const modal = document.getElementById('clipboardModal');
  const textarea = document.getElementById('clipboardTextarea');
  if (!modal || !textarea) return;
  textarea.readOnly = state.readOnlyMode;
  const copyBtn = document.getElementById('btnClipboardCopy');
  if (copyBtn) copyBtn.style.display = state.uploadOnlyMode ? 'none' : 'inline-flex';
  modal.classList.add('active');

  if (state.uploadOnlyMode) {
    textarea.value = '';
    setTimeout(() => textarea.focus(), 80);
    return;
  }

  textarea.value = state.language === 'bn' ? 'লোড হচ্ছে...' : 'Loading...';
  try {
    const data = await apiGet('/api/clipboard');
    textarea.value = data.text || '';
  } catch (err) {
    textarea.value = '';
    showToast(`Failed to load clipboard: ${err.message}`, true);
  }
  setTimeout(() => textarea.focus(), 80);
}

function closeClipboardModal() {
  const modal = document.getElementById('clipboardModal');
  if (modal) modal.classList.remove('active');
}

async function saveClipboardText() {
  if (state.readOnlyMode) {
    showToast(state.language === 'bn' ? 'সার্ভার রিড-অনলি মোডে আছে' : 'Server is in Read-Only mode', true);
    return;
  }
  const textarea = document.getElementById('clipboardTextarea');
  if (!textarea) return;
  try {
    await apiPost('/api/clipboard', { text: textarea.value });
    showToast(state.language === 'bn' ? 'ক্লিপবোর্ড পাঠানো হয়েছে' : 'Shared clipboard updated');
    if (state.uploadOnlyMode) {
      textarea.value = '';
    }
    closeClipboardModal();
  } catch (err) {
    showToast(`Failed to send text: ${err.message}`, true);
  }
}

async function copyClipboardText() {
  const textarea = document.getElementById('clipboardTextarea');
  if (!textarea) return;
  try {
    await navigator.clipboard.writeText(textarea.value);
    showToast(state.language === 'bn' ? 'কপি হয়েছে' : 'Copied to clipboard');
  } catch (e) {
    textarea.select();
    document.execCommand('copy');
    showToast(state.language === 'bn' ? 'কপি হয়েছে' : 'Copied to clipboard');
  }
}

async function clearClipboardText() {
  if (state.readOnlyMode) return;
  const textarea = document.getElementById('clipboardTextarea');
  if (textarea) textarea.value = '';
  try {
    await apiPost('/api/clipboard', { text: '' });
    showToast(state.language === 'bn' ? 'ক্লিপবোর্ড মুছে ফেলা হয়েছে' : 'Shared clipboard cleared');
  } catch (err) {
    showToast(`Failed: ${err.message}`, true);
  }
}

async function sendDropboxNote() {
  const input = document.getElementById('dropboxNoteInput');
  if (!input) return;
  const text = input.value.trim();
  if (!text) return;
  try {
    await apiPost('/api/clipboard', { text });
    input.value = '';
    showToast(state.language === 'bn' ? 'নোট ডিভাইসে পাঠানো হয়েছে' : 'Note sent to device');
  } catch (err) {
    showToast(`Failed: ${err.message}`, true);
  }
}

function handleDropboxDragEnter(e) {
  e.preventDefault();
  e.stopPropagation();
  const dz = document.getElementById('dropboxDropzone');
  if (dz) dz.classList.add('drag-active');
}

function handleDropboxDragOver(e) {
  e.preventDefault();
  e.stopPropagation();
  if (e.dataTransfer) e.dataTransfer.dropEffect = 'copy';
}

function handleDropboxDragLeave(e) {
  e.preventDefault();
  e.stopPropagation();
  const dz = document.getElementById('dropboxDropzone');
  if (dz) dz.classList.remove('drag-active');
}

function handleDropboxDrop(e) {
  e.preventDefault();
  e.stopPropagation();
  const dz = document.getElementById('dropboxDropzone');
  if (dz) dz.classList.remove('drag-active');
  if (e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length > 0) {
    uploadFileList(1, Array.from(e.dataTransfer.files));
  }
}

function handleDropboxFileInput(event) {
  const files = event.target.files;
  if (files && files.length > 0) {
    uploadFileList(1, Array.from(files));
  }
  event.target.value = '';
}

// ============================================================
// Text Editor
// ============================================================
async function openTextEditor(path) {
  state.currentEditingFile = path;
  const modal = document.getElementById('textEditorModal');
  const textarea = document.getElementById('textEditorContent');
  const title = document.getElementById('textEditorTitle');
  const filename = path.split('/').pop();

  title.textContent = state.readOnlyMode ? `Viewing: ${filename}` : `Editing: ${filename}`;
  textarea.value = 'Loading file contents...';
  textarea.readOnly = state.readOnlyMode;
  modal.classList.add('active');

  try {
    const res = await fetch(`/api/fs/read-text?path=${encodeURIComponent(path)}`, {
      credentials: 'same-origin',
      headers: getAuthHeaders()
    });
    if (res.status === 401) {
      handleAuthError(res);
      return;
    }
    if (!res.ok) throw new Error('Could not read file');
    textarea.value = await res.text();
    updateTextEditorStats();
  } catch (err) {
    textarea.value = `Error loading file: ${err.message}`;
  }
}

function updateTextEditorStats() {
  const text = document.getElementById('textEditorContent').value;
  const lines = text.length === 0 ? 0 : text.split('\n').length;
  const chars = text.length;
  document.getElementById('editorStats').textContent = `Lines: ${lines} | Characters: ${chars}`;
}

async function saveTextFile() {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  if (!state.currentEditingFile) return;
  const content = document.getElementById('textEditorContent').value;

  try {
    await apiPost('/api/fs/save-text', {
      path: state.currentEditingFile,
      content
    });
    showToast('File saved');
    closeTextEditorModal();
    refreshPane(state.activePaneId);
  } catch (err) {
    showToast(`Failed to save: ${err.message}`, true);
  }
}

function closeTextEditorModal() {
  const modal = document.getElementById('textEditorModal');
  if (!modal || !modal.classList.contains('active')) return;
  modal.classList.remove('active');
  state.currentEditingFile = null;
}

// ============================================================
// Incremental File Selection (No Full DOM Rebuild!)
// ============================================================
function findRenderedElementByPath(paneId, path) {
  const pane = state[`pane${paneId}`];
  const container = pane.viewMode === 'grid'
    ? document.getElementById(`fileGrid${paneId}`)
    : document.getElementById(`fileTbody${paneId}`);
  if (!container) return null;

  const selector = pane.viewMode === 'grid' ? '.grid-card' : 'tr';
  const items = container.querySelectorAll(selector);
  for (let i = 0; i < items.length; i++) {
    if (items[i].getAttribute('data-path') === path) {
      return items[i];
    }
  }
  return null;
}

function toggleFileSelect(paneId, path, checked) {
  const pane = state[`pane${paneId}`];
  if (checked) {
    pane.selected.add(path);
  } else {
    pane.selected.delete(path);
  }

  const el = findRenderedElementByPath(paneId, path);
  if (el) {
    el.classList.toggle('selected', checked);
    const cb = el.querySelector('input[type="checkbox"]');
    if (cb && cb.checked !== checked) cb.checked = checked;
  }

  syncSelectAllCheckbox(paneId);
  updateBatchBar(paneId);
  updateStatusBar(paneId);
  if (paneId === state.activePaneId) updateMobileBottomBar();
}

function toggleSelectAll(checkbox, paneId) {
  const pane = state[`pane${paneId}`];
  const checked = Boolean(checkbox.checked);

  if (checked) {
    pane.filteredFiles.forEach(f => pane.selected.add(f.path));
  } else {
    pane.selected.clear();
  }

  applySelectionStateToRenderedDom(paneId);
  syncSelectAllCheckbox(paneId);
  updateBatchBar(paneId);
  updateStatusBar(paneId);
  if (paneId === state.activePaneId) updateMobileBottomBar();
}

function clearSelection(paneId) {
  const pane = state[`pane${paneId}`];
  if (pane.selected.size === 0) return;
  pane.selected.clear();
  applySelectionStateToRenderedDom(paneId);
  syncSelectAllCheckbox(paneId);
  updateBatchBar(paneId);
  updateStatusBar(paneId);
  if (paneId === state.activePaneId) updateMobileBottomBar();
}

function applySelectionStateToRenderedDom(paneId) {
  const pane = state[`pane${paneId}`];
  const container = pane.viewMode === 'grid'
    ? document.getElementById(`fileGrid${paneId}`)
    : document.getElementById(`fileTbody${paneId}`);
  if (!container) return;

  const selector = pane.viewMode === 'grid' ? '.grid-card' : 'tr';
  container.querySelectorAll(selector).forEach(el => {
    const path = el.getAttribute('data-path');
    const isSel = pane.selected.has(path);
    el.classList.toggle('selected', isSel);
    const cb = el.querySelector('input[type="checkbox"]');
    if (cb) cb.checked = isSel;
  });
}

function syncSelectAllCheckbox(paneId) {
  const pane = state[`pane${paneId}`];
  const cb = document.getElementById(`selectAll${paneId}`);
  if (!cb) return;
  const total = pane.filteredFiles.length;
  const sel = pane.selected.size;
  cb.checked = total > 0 && sel >= total;
  cb.indeterminate = sel > 0 && sel < total;
}

function updateBatchBar(paneId) {
  const pane = state[`pane${paneId}`];
  const bar = document.getElementById(`batchBar${paneId}`);
  const countSpan = document.getElementById(`selectedCount${paneId}`);
  if (!bar || !countSpan) return;

  if (pane.selected.size > 0) {
    bar.style.display = 'flex';
    countSpan.textContent = String(pane.selected.size);
  } else {
    bar.style.display = 'none';
  }
}

// ============================================================
// File Operations (Download, ZIP, Delete, Copy, Move)
// ============================================================
function downloadFile(path) {
  window.open(`/api/fs/download?path=${encodeURIComponent(path)}${getAuthParam()}`, '_blank');
}

function downloadSelectedAsZip(paneId) {
  const pane = state[`pane${paneId}`];
  const paths = Array.from(pane.selected);
  if (paths.length === 0) return;
  const pathsParam = encodeURIComponent(paths.join(','));
  window.open(`/api/fs/zip?paths=${pathsParam}${getAuthParam()}`, '_blank');
}

async function deleteSelected(paneId) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  const pane = state[`pane${paneId}`];
  const paths = Array.from(pane.selected);
  if (paths.length === 0) return;

  if (!confirm(`Delete ${paths.length} selected item(s)?`)) return;

  try {
    await apiPost('/api/fs/delete', { paths });
    showToast(`Deleted ${paths.length} item(s)`);
    pane.selected.clear();
    refreshPane(paneId);
    loadStorageInfo();
  } catch (err) {
    showToast(`Delete failed: ${err.message}`, true);
  }
}

async function deleteSingle(paneId, path) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  const filename = path.split('/').pop();
  if (!confirm(`Delete "${filename}"?`)) return;

  try {
    await apiPost('/api/fs/delete', { paths: [path] });
    showToast(`Deleted "${filename}"`);
    refreshPane(paneId);
    loadStorageInfo();
  } catch (err) {
    showToast(`Delete failed: ${err.message}`, true);
  }
}

async function copySelectedToOtherPane(fromPaneId) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  const toPaneId = fromPaneId === 1 ? 2 : 1;
  const fromPane = state[`pane${fromPaneId}`];
  const toPane = state[`pane${toPaneId}`];
  const paths = Array.from(fromPane.selected);
  if (paths.length === 0) return;

  try {
    showToast(`Copying ${paths.length} item(s)...`);
    await apiPost('/api/fs/copy', { sources: paths, destinationDir: toPane.path });
    showToast(`Copied to Pane ${toPaneId === 1 ? 'A' : 'B'}`);
    fromPane.selected.clear();
    refreshPane(1);
    refreshPane(2);
    loadStorageInfo();
  } catch (err) {
    showToast(`Copy failed: ${err.message}`, true);
  }
}

async function moveSelectedToOtherPane(fromPaneId) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  const toPaneId = fromPaneId === 1 ? 2 : 1;
  const fromPane = state[`pane${fromPaneId}`];
  const toPane = state[`pane${toPaneId}`];
  const paths = Array.from(fromPane.selected);
  if (paths.length === 0) return;

  try {
    showToast(`Moving ${paths.length} item(s)...`);
    await apiPost('/api/fs/rename', { sources: paths, destinationDir: toPane.path });
    showToast(`Moved to Pane ${toPaneId === 1 ? 'A' : 'B'}`);
    fromPane.selected.clear();
    refreshPane(1);
    refreshPane(2);
    loadStorageInfo();
  } catch (err) {
    showToast(`Move failed: ${err.message}`, true);
  }
}

// ============================================================
// Drag & Drop Overlay + Real-Time Upload Engine (Speed / ETA / Cancel)
// ============================================================
function triggerUpload(paneId) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode. Uploads are disabled.', true);
    return;
  }
  const fileInput = document.getElementById(`fileInput${paneId}`);
  if (fileInput) fileInput.click();
}

function handleFileUpload(event, paneId) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode. Uploads are disabled.', true);
    event.target.value = '';
    return;
  }
  const files = event.target.files;
  if (!files || files.length === 0) return;
  uploadFileList(paneId, Array.from(files));
  event.target.value = '';
}

function handleDragEnter(e, paneId) {
  e.preventDefault();
  e.stopPropagation();
  if (state.readOnlyMode) return;
  if (e.dataTransfer && e.dataTransfer.types && !Array.from(e.dataTransfer.types).includes('Files')) return;

  dragDepth[paneId] = (dragDepth[paneId] || 0) + 1;
  const container = document.getElementById(`fileListContainer${paneId}`);
  const targetLabel = document.getElementById(`dropTargetPath${paneId}`);
  if (targetLabel) targetLabel.textContent = state[`pane${paneId}`].path || '/';
  if (container) container.classList.add('drag-active');
}

function handleDragOver(e, paneId) {
  e.preventDefault();
  e.stopPropagation();
  if (e.dataTransfer) {
    e.dataTransfer.dropEffect = state.readOnlyMode ? 'none' : 'copy';
  }
}

function handleDragLeave(e, paneId) {
  e.preventDefault();
  e.stopPropagation();
  dragDepth[paneId] = Math.max(0, (dragDepth[paneId] || 1) - 1);
  if (dragDepth[paneId] === 0) {
    const container = document.getElementById(`fileListContainer${paneId}`);
    if (container) container.classList.remove('drag-active');
  }
}

function handleDrop(e, paneId) {
  e.preventDefault();
  e.stopPropagation();
  dragDepth[paneId] = 0;
  const container = document.getElementById(`fileListContainer${paneId}`);
  if (container) container.classList.remove('drag-active');

  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode. Uploads are disabled.', true);
    return;
  }
  const dt = e.dataTransfer;
  if (dt && dt.files && dt.files.length > 0) {
    uploadFileList(paneId, Array.from(dt.files));
  }
}

async function uploadFileList(paneId, files) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode.', true);
    return;
  }
  if (uploadState.active) {
    showToast('An upload is already in progress. Cancel or wait for it to finish.', true);
    return;
  }

  const maxBytes = state.maxUploadBytes || 0;
  const validFiles = [];
  for (const file of files) {
    if (maxBytes > 0 && file.size > maxBytes) {
      showToast(`Skipped "${file.name}" — exceeds ${formatFileSize(maxBytes)} limit`, true);
    } else {
      validFiles.push(file);
    }
  }
  if (validFiles.length === 0) return;

  const pane = state[`pane${paneId}`];
  const container = document.getElementById('uploadProgressContainer');
  const title = document.getElementById('uploadTitle');
  const bar = document.getElementById('uploadProgressBar');
  const statusText = document.getElementById('uploadStatusText');
  const speedEtaEl = document.getElementById('uploadSpeedEta');
  const btnCancel = document.getElementById('btnCancelUpload');
  const btnDismiss = document.getElementById('btnDismissUpload');

  clearTimeout(uploadState.dismissTimer);
  uploadState.active = true;
  uploadState.cancelled = false;
  uploadState.xhr = null;

  container.style.display = 'block';
  bar.style.width = '0%';
  bar.classList.remove('done');
  if (btnCancel) btnCancel.style.display = 'inline-flex';
  if (btnDismiss) btnDismiss.style.display = 'none';
  if (speedEtaEl) speedEtaEl.textContent = '';

  const totalFiles = validFiles.length;
  const totalBytesAll = validFiles.reduce((acc, f) => acc + (f.size || 0), 0);
  let completedBytesBeforeCurrent = 0;
  let uploadedCount = 0;

  // Rolling speed tracking
  let smoothedSpeed = 0;
  let lastTickTime = performance.now();
  let lastTickBytes = 0;

  for (let i = 0; i < totalFiles; i++) {
    if (uploadState.cancelled) break;

    const file = validFiles[i];
    title.textContent = `Uploading (${i + 1}/${totalFiles}): ${file.name}`;
    statusText.textContent = `${formatFileSize(file.size)}`;

    const formData = new FormData();
    formData.append('destinationDir', state.uploadOnlyMode ? '/' : pane.path);
    formData.append('file', file);

    try {
      await uploadSingleFileXhr(formData, (loaded, total) => {
        const currentLoaded = Math.min(loaded, file.size || total || loaded);
        const totalLoaded = completedBytesBeforeCurrent + currentLoaded;
        const pct = totalBytesAll > 0
          ? Math.min(100, (totalLoaded / totalBytesAll) * 100)
          : ((i + (total > 0 ? loaded / total : 0)) / totalFiles) * 100;

        bar.style.width = `${pct.toFixed(1)}%`;
        statusText.textContent = `${formatFileSize(totalLoaded)} / ${formatFileSize(totalBytesAll)} (${Math.round(pct)}%)`;

        const now = performance.now();
        const dtSec = (now - lastTickTime) / 1000;
        if (dtSec >= 0.25) {
          const deltaBytes = Math.max(0, totalLoaded - lastTickBytes);
          const instantSpeed = deltaBytes / dtSec;
          smoothedSpeed = smoothedSpeed === 0 ? instantSpeed : (smoothedSpeed * 0.65 + instantSpeed * 0.35);
          lastTickTime = now;
          lastTickBytes = totalLoaded;

          if (speedEtaEl && smoothedSpeed > 0) {
            const remainingBytes = Math.max(0, totalBytesAll - totalLoaded);
            const etaSec = remainingBytes / smoothedSpeed;
            speedEtaEl.textContent = `${formatFileSize(smoothedSpeed)}/s · ${formatEta(etaSec)}`;
          }
        }
      });

      completedBytesBeforeCurrent += (file.size || 0);
      uploadedCount++;
    } catch (err) {
      if (err && err.aborted) {
        break;
      }
      showToast(`Failed uploading ${file.name}: ${err.message}`, true);
    }
  }

  uploadState.active = false;
  uploadState.xhr = null;
  if (btnCancel) btnCancel.style.display = 'none';
  if (btnDismiss) btnDismiss.style.display = 'inline-flex';

  if (uploadState.cancelled) {
    title.textContent = `Upload Cancelled (${uploadedCount}/${totalFiles})`;
    statusText.textContent = uploadedCount > 0 ? `${uploadedCount} file(s) saved before cancel` : 'Transfer aborted';
    if (speedEtaEl) speedEtaEl.textContent = '';
    showToast('Upload cancelled');
  } else {
    bar.style.width = '100%';
    bar.classList.add('done');
    title.textContent = `Upload Complete (${uploadedCount}/${totalFiles})`;
    statusText.textContent = uploadedCount > 0 ? 'All files transferred successfully' : 'No files uploaded';
    if (speedEtaEl) speedEtaEl.textContent = '100%';
    if (uploadedCount > 0) showToast(`Uploaded ${uploadedCount} file(s)`);
  }

  if (uploadedCount > 0 && !state.uploadOnlyMode) {
    refreshPane(paneId);
    loadStorageInfo();
  }

  uploadState.dismissTimer = setTimeout(() => {
    container.style.display = 'none';
  }, 3800);
}

function uploadSingleFileXhr(formData, onProgress) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    uploadState.xhr = xhr;
    xhr.open('POST', '/api/fs/upload', true);
    xhr.withCredentials = true;

    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) {
        onProgress(e.loaded, e.total);
      }
    };

    xhr.onload = () => {
      if (xhr.status === 401) {
        showAuthModal();
        reject(new Error('Authentication Required'));
        return;
      }
      if (xhr.status >= 200 && xhr.status < 300) {
        resolve(xhr.response);
      } else {
        reject(new Error(xhr.responseText || `HTTP ${xhr.status}`));
      }
    };

    xhr.onabort = () => {
      const err = new Error('Upload aborted');
      err.aborted = true;
      reject(err);
    };

    xhr.onerror = () => reject(new Error('Network error during upload'));
    xhr.send(formData);
  });
}

function cancelActiveUpload() {
  if (!uploadState.active) return;
  uploadState.cancelled = true;
  if (uploadState.xhr) {
    uploadState.xhr.abort();
  }
}

function dismissUploadBox() {
  clearTimeout(uploadState.dismissTimer);
  document.getElementById('uploadProgressContainer').style.display = 'none';
}

// ============================================================
// Input Modals (New Folder & Rename)
// ============================================================
let inputModalCallback = null;

function showNewFolderModal(paneId) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  const pane = state[`pane${paneId}`];
  document.getElementById('inputModalTitle').textContent = 'Create New Folder';
  document.getElementById('inputModalLabel').textContent = 'Folder Name:';
  const field = document.getElementById('inputModalField');
  field.value = '';

  inputModalCallback = async (val) => {
    if (!val) return;
    try {
      await apiPost('/api/fs/mkdir', { parentDir: pane.path, name: val });
      showToast(`Created folder "${val}"`);
      refreshPane(paneId);
      loadDirectoryTree('/');
    } catch (err) {
      showToast(`Failed: ${err.message}`, true);
    }
  };

  document.getElementById('inputModal').classList.add('active');
  setTimeout(() => field.focus(), 60);
}

function promptRename(paneId, oldPath, oldName) {
  if (state.readOnlyMode) {
    showToast('Server is in Read-Only mode', true);
    return;
  }
  document.getElementById('inputModalTitle').textContent = 'Rename Item';
  document.getElementById('inputModalLabel').textContent = 'New Name:';
  const field = document.getElementById('inputModalField');
  field.value = oldName;

  inputModalCallback = async (val) => {
    if (!val || val === oldName) return;
    try {
      await apiPost('/api/fs/rename-item', { path: oldPath, newName: val });
      showToast(`Renamed to "${val}"`);
      refreshPane(paneId);
      loadDirectoryTree('/');
    } catch (err) {
      showToast(`Failed: ${err.message}`, true);
    }
  };

  document.getElementById('inputModal').classList.add('active');
  setTimeout(() => {
    field.focus();
    const dotIdx = oldName.lastIndexOf('.');
    if (dotIdx > 0) {
      field.setSelectionRange(0, dotIdx);
    } else {
      field.select();
    }
  }, 60);
}

function confirmInputModal() {
  const val = document.getElementById('inputModalField').value.trim();
  const cb = inputModalCallback;
  closeInputModal();
  if (cb) cb(val);
}

function closeInputModal() {
  const modal = document.getElementById('inputModal');
  if (modal) modal.classList.remove('active');
  inputModalCallback = null;
}

// ============================================================
// Server Capabilities & Storage Info
// ============================================================
function applyServerCapabilities(info) {
  if (!info) return;
  const readOnly = Boolean(info.readOnlyMode);
  const uploadOnly = Boolean(info.uploadOnlyMode);
  const readChanged = state.readOnlyMode !== readOnly;
  const uploadChanged = state.uploadOnlyMode !== uploadOnly;
  state.readOnlyMode = readOnly;
  state.uploadOnlyMode = uploadOnly;
  if (typeof info.requirePin === 'boolean') {
    state.requirePin = info.requirePin;
  }
  state.maxUploadBytes = Number(info.maxUploadBytes) || 0;

  if (!localStorage.getItem('wfs_lang') && (info.language === 'bn' || info.language === 'en')) {
    applyLanguage(info.language);
  } else {
    updateDropboxLimitHint();
  }

  document.body.classList.toggle('read-only', readOnly);
  document.body.classList.toggle('upload-only', uploadOnly);

  const badge = document.getElementById('readOnlyBadge');
  if (badge) badge.style.display = readOnly ? 'inline-flex' : 'none';

  const uploadBadge = document.getElementById('uploadOnlyBadge');
  if (uploadBadge) uploadBadge.style.display = uploadOnly ? 'inline-flex' : 'none';

  const logoutBtn = document.getElementById('btnLogout');
  if (logoutBtn) logoutBtn.style.display = state.requirePin ? 'inline-flex' : 'none';

  const editor = document.getElementById('textEditorContent');
  if (editor) editor.readOnly = readOnly;

  updateMobileBottomBar();

  if (readChanged && !uploadOnly) {
    renderFiles(1);
    if (state.isDualPane) renderFiles(2);
  }
  if (uploadChanged && !uploadOnly) {
    loadDirectory(1, '/', 0);
    loadDirectoryTree('/');
  }
}

async function loadStorageInfo() {
  try {
    const info = await apiGet('/api/system/info');
    state.deviceInfo = info;
    applyServerCapabilities(info);

    document.getElementById('deviceHostName').textContent = info.deviceModel || 'Android Device';
    const textEl = document.getElementById('storageText');
    const pctEl = document.getElementById('storagePercent');
    const barEl = document.getElementById('storageBar');

    if (textEl && barEl && info.storage) {
      const free = formatFileSize(info.storage.freeBytes);
      const total = formatFileSize(info.storage.totalBytes);
      const usedPct = info.storage.usedPercent || 0;

      textEl.textContent = `${free} free of ${total}`;
      if (pctEl) pctEl.textContent = `${usedPct}%`;
      barEl.style.width = `${usedPct}%`;
      barEl.classList.toggle('warn', usedPct >= 80 && usedPct < 92);
      barEl.classList.toggle('crit', usedPct >= 92);
    }
  } catch (err) {
    console.warn('Could not fetch storage info:', err);
  }
}

function showServerInfoModal() {
  const modal = document.getElementById('infoModal');
  const body = document.getElementById('infoModalBody');
  modal.classList.add('active');

  body.innerHTML = '<div class="spinner"></div>';
  loadStorageInfo().then(() => renderInfoModalContent());
}

function renderInfoModalContent() {
  const info = state.deviceInfo || {};
  const s = info.storage || {};
  const uploadLimitStr = info.maxUploadSizeMb > 0
    ? (info.maxUploadSizeMb >= 1024 ? `${info.maxUploadSizeMb / 1024} GB` : `${info.maxUploadSizeMb} MB`)
    : 'Unlimited';
  const autoStopStr = info.idleTimeoutMinutes > 0 ? `${info.idleTimeoutMinutes} min` : 'Off';

  const html = `
    <table class="info-table">
      <tr><td>Device Model</td><td>${escapeHtml(info.deviceModel || 'Android')}</td></tr>
      <tr><td>Android OS</td><td>${escapeHtml(info.androidVersion || 'Android')} (SDK ${info.sdkInt || ''})</td></tr>
      <tr><td>Server Port</td><td>${info.port || 8080}</td></tr>
      <tr><td>Access Mode</td><td>${info.uploadOnlyMode ? 'Upload-Only (Dropbox)' : (info.readOnlyMode ? 'Read-Only' : 'Full Read / Write')}</td></tr>
      <tr><td>Hidden Files</td><td>${info.showHiddenFiles ? 'Visible' : 'Hidden'}</td></tr>
      <tr><td>Max Upload Size</td><td>${uploadLimitStr}</td></tr>
      <tr><td>Idle Auto-Stop</td><td>${autoStopStr}</td></tr>
      <tr><td>Storage Path</td><td>${escapeHtml(info.rootPath || '/storage/emulated/0')}</td></tr>
      <tr><td>Total Capacity</td><td>${formatFileSize(s.totalBytes || 0)}</td></tr>
      <tr><td>Free Space</td><td>${formatFileSize(s.freeBytes || 0)}</td></tr>
      <tr><td>Used Space</td><td>${formatFileSize(s.usedBytes || 0)} (${s.usedPercent || 0}%)</td></tr>
      <tr><td>Network Interfaces</td><td>${(info.interfaces || []).map(i => `${escapeHtml(i.name)}: ${escapeHtml(i.ip)}`).join('<br>')}</td></tr>
    </table>
  `;
  document.getElementById('infoModalBody').innerHTML = html;
}

function closeInfoModal() {
  const modal = document.getElementById('infoModal');
  if (modal) modal.classList.remove('active');
}

// ============================================================
// View Mode, Sorting, Search & Utilities
// ============================================================
function refreshPane(paneId) {
  const pane = state[`pane${paneId}`];
  loadDirectory(paneId, pane.path);
}

function toggleViewMode(paneId) {
  const pane = state[`pane${paneId}`];
  pane.viewMode = pane.viewMode === 'list' ? 'grid' : 'list';

  const iconUse = document.querySelector(`#viewModeIcon${paneId} use`);
  if (iconUse) {
    iconUse.setAttribute('href', pane.viewMode === 'grid' ? '#ic-list' : '#ic-grid');
  }

  if (paneId === state.activePaneId) updateMobileBottomBar();
  renderFiles(paneId);
}

function updateSortIndicators(paneId) {
  const pane = state[`pane${paneId}`];
  ['Name', 'Size', 'Date'].forEach(f => {
    const el = document.getElementById(`sort${f}${paneId}`);
    if (el) {
      el.textContent = '';
      el.title = '';
    }
  });

  const fieldKey = pane.sortField === 'name' ? 'Name' : (pane.sortField === 'size' ? 'Size' : 'Date');
  const ind = document.getElementById(`sort${fieldKey}${paneId}`);
  if (ind) {
    const secField = pane.secondarySortField || (pane.sortField === 'name' ? 'size' : 'name');
    const secKey = secField === 'name' ? 'Name' : (secField === 'size' ? 'Size' : 'Date');
    ind.textContent = pane.sortAsc ? ' ▲' : ' ▼';
    ind.title = `Primary: ${fieldKey} (${pane.sortAsc ? 'Asc' : 'Desc'}), Secondary: ${secKey}`;
  }
}

function sortFiles(paneId, field) {
  const pane = state[`pane${paneId}`];
  if (pane.sortField === field) {
    pane.sortAsc = !pane.sortAsc;
  } else {
    pane.secondarySortField = pane.sortField;
    pane.secondarySortAsc = pane.sortAsc;
    pane.sortField = field;
    pane.sortAsc = true;
  }

  saveSortPreference(paneId);
  updateSortIndicators(paneId);
  renderFiles(paneId);
}

function clearSearch(paneId) {
  clearTimeout(searchTimers[paneId]);
  const input = document.getElementById(`search${paneId}`);
  const box = document.getElementById(`searchBox${paneId}`);
  if (input) input.value = '';
  if (box) box.classList.remove('has-query');
  state[`pane${paneId}`].search = '';
  renderFiles(paneId);
}

function getFileBadgeInfo(file) {
  if (file.isDir) {
    return { iconId: 'ic-folder-filled', badgeClass: 'badge-folder', ext: '' };
  }
  const ext = getExtension(file.name).toLowerCase();
  switch (ext) {
    case 'jpg': case 'jpeg': case 'png': case 'gif': case 'webp': case 'bmp': case 'svg':
      return { iconId: 'ic-image', badgeClass: 'badge-image', ext };
    case 'mp4': case 'mkv': case 'webm': case 'mov': case '3gp': case 'avi':
      return { iconId: 'ic-video', badgeClass: 'badge-video', ext };
    case 'mp3': case 'wav': case 'ogg': case 'flac': case 'm4a': case 'aac':
      return { iconId: 'ic-audio', badgeClass: 'badge-audio', ext };
    case 'zip': case 'rar': case '7z': case 'tar': case 'gz': case 'bz2':
      return { iconId: 'ic-archive', badgeClass: 'badge-archive', ext };
    case 'apk': case 'aab':
      return { iconId: 'ic-apk', badgeClass: 'badge-apk', ext };
    case 'pdf':
      return { iconId: 'ic-doc', badgeClass: 'badge-pdf', ext };
    case 'json': case 'xml': case 'html': case 'css': case 'js': case 'ts': case 'kt': case 'java': case 'py': case 'sh': case 'yml': case 'yaml':
      return { iconId: 'ic-code', badgeClass: 'badge-code', ext };
    case 'doc': case 'docx': case 'txt': case 'md': case 'log': case 'csv': case 'xls': case 'xlsx': case 'ppt': case 'pptx':
      return { iconId: 'ic-doc', badgeClass: 'badge-doc', ext };
    default:
      return { iconId: 'ic-file', badgeClass: 'badge-default', ext };
  }
}

function isImageFile(filename) {
  const ext = getExtension(filename).toLowerCase();
  return ['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp'].includes(ext);
}

function isVideoFile(filename) {
  const ext = getExtension(filename).toLowerCase();
  return ['mp4', 'mkv', 'webm', 'mov', '3gp', 'avi'].includes(ext);
}

function getExtension(filename) {
  const idx = filename.lastIndexOf('.');
  return idx > 0 ? filename.substring(idx + 1) : '';
}

function formatFileSize(bytes) {
  if (!bytes || bytes <= 0) return '0 B';
  const k = 1024;
  const sizes = ['B', 'KB', 'MB', 'GB', 'TB'];
  const i = Math.min(sizes.length - 1, Math.floor(Math.log(bytes) / Math.log(k)));
  return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
}

function formatEta(seconds) {
  if (!isFinite(seconds) || seconds < 0) return '';
  if (seconds < 1) return '< 1s';
  if (seconds < 60) return `${Math.ceil(seconds)}s left`;
  const mins = Math.floor(seconds / 60);
  const secs = Math.ceil(seconds % 60);
  return `${mins}m ${secs}s left`;
}

function formatDate(timestamp) {
  if (!timestamp) return '—';
  const d = new Date(timestamp);
  return d.toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit'
  });
}

function escapeHtml(str) {
  if (!str) return '';
  return String(str)
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function escapeJs(str) {
  if (!str) return '';
  return String(str)
    .replace(/\\/g, '\\\\')
    .replace(/'/g, "\\'")
    .replace(/"/g, '\\"');
}

let toastTimer = null;
function showToast(msg, isError = false) {
  const toast = document.getElementById('toast');
  if (!toast) return;
  toast.textContent = msg;
  toast.style.borderLeftColor = isError ? 'var(--accent-danger)' : 'var(--accent-primary)';
  toast.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    toast.classList.remove('show');
  }, 3000);
}
