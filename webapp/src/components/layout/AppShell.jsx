import React, { useEffect, useState } from 'react'
import { Navigate, useLocation, useNavigate, useNavigationType } from 'react-router-dom'
import { useTranslation } from 'react-i18next'
import { legacyRedirect, parsePath, pathFor } from '../../utils/routes.js'
import { useAuth } from '../../hooks/useAuth.js'
import { useAiChatQuota } from '../../hooks/useAiChat.js'
import { useTheme } from '../../hooks/useTheme.js'
import LoginForm from '../auth/LoginForm.jsx'
import MagicLinkHandler from '../auth/MagicLinkHandler.jsx'
import MFALoginModal from '../auth/MFALoginModal.jsx'
import ProfileModal from '../auth/ProfileModal.jsx'
import PremiumBadge from '../common/PremiumBadge.jsx'
import AiChatPanel from '../aichat/AiChatPanel.jsx'
import SuggestVideoModal from '../suggestions/SuggestVideoModal.jsx'
import HistoryView from '../history/HistoryView.jsx'
import DeleteConfirmModal from '../modals/DeleteConfirmModal.jsx'
import { CommentPanel } from '../comments/index.js'
import { PublicFeed } from '../video/VideoFeed.jsx'
import ExploreView from '../explore/ExploreView.jsx'
import LibraryView from '../library/LibraryView.jsx'
import ComingSoon from './ComingSoon.jsx'
import MobileNavMenu from './MobileNavMenu.jsx'
import AdminView from '../admin/AdminView.jsx'
import ReportPage from '../report/ReportPage.jsx'
import SettingsPage from '../settings/SettingsPage.jsx'
import DonatePage from '../payments/DonatePage.jsx'
import ActivityBar from '../common/ActivityBar.jsx'
import UpdateBanner from './UpdateBanner.jsx'
import LanguageSwitcher from '../common/LanguageSwitcher.jsx'
import NotificationBell from '../notifications/NotificationBell.jsx'
import { useNotificationStream } from '../../hooks/useNotifications.js'
import { useLocaleSync } from '../../hooks/useLocaleSync.js'
import { usePaymentsConfig } from '../../hooks/usePayments.js'
import { useAppInfo } from '../../hooks/useAppInfo.js'
import { notificationNav } from '../../utils/notificationText.js'
import { userCanReport } from '../../utils/roles.js'

// Mobile bottom nav (no side nav on mobile). Secondary actions live in the
// settings menu (MobileNavMenu), shown once logged in.
const MOBILE_NAV = [
  { key: 'home',     icon: 'home',          labelKey: 'navHome'     },
  { key: 'library',  icon: 'video_library', labelKey: 'navLibrary'  },
  { key: 'explore',  icon: 'explore',       labelKey: 'navExplore'  },
  { key: 'history',  icon: 'history',       labelKey: 'navHistory'  },
]

const SIDE_NAV = [
  { key: 'home',     icon: 'home',                labelKey: 'navHome'    },
  { key: 'explore',  icon: 'explore',             labelKey: 'navExplore' },
  { key: 'library',  icon: 'video_library',       labelKey: 'navLibrary' },
  { key: 'history',  icon: 'history',             labelKey: 'navHistory' },
  { key: 'donate',   icon: 'volunteer_activism',  labelKey: 'navDonate'  },
  { key: 'admin',    icon: 'admin_panel_settings', labelKey: 'navAdmin',  requiresAdmin: true },
]

// Guests have no overflow menu, so Support gets its own bottom-nav tab
const GUEST_MOBILE_NAV = { key: 'donate', icon: 'volunteer_activism', labelKey: 'navDonate' }
// Pages that scroll inside <main> (everything except Home, which is a reel)
const SCROLL_NAVS = ['explore', 'admin', 'settings', 'report', 'library', 'history', 'donate']

// Rendered in the sidebar just above the Settings button (pinned to the bottom)
const REPORT_NAV = { key: 'report', icon: 'bug_report', labelKey: 'navReport', requiresAdmin: true }

export default function AppShell() {
  const { t } = useTranslation(['shell', 'common', 'aiChat'])
  const { isLoggedIn, user, logout, sessionNotice, clearSessionNotice } = useAuth()
  const reporter = userCanReport(user)
  const { theme, toggle: toggleTheme } = useTheme()
  const { enabled: paymentsEnabled } = usePaymentsConfig()
  const { isStaging } = useAppInfo()
  const [message,       setMessage]       = useState(null)
  const [mfaModal,      setMfaModal]      = useState({ show: false, pendingData: null })
  const [profileOpen,   setProfileOpen]   = useState(false)
  const [suggestOpen,   setSuggestOpen]   = useState(false)
  const [chatOpen,      setChatOpen]      = useState(false)
  const { data: chatQuota } = useAiChatQuota()
  const chatEnabled = !!isLoggedIn && chatQuota?.enabled === true
  const [donateNonce,     setDonateNonce]     = useState(0)
  const [deleteModal,   setDeleteModal]   = useState({ show: false, video: null })

  // The URL decides the page (ADR-0041). '/' is Explore, not the autoplay feed: the feed preloads several videos.
  const location = useLocation()
  const navigate = useNavigate()
  const navType = useNavigationType()
  // Old share links (/?v=, /?l=) are rewritten to their path before anything renders
  const legacyTo = location.pathname === '/' ? legacyRedirect(location.search) : null
  // Video/comment deep link of the first URL: /v/<id>[?c=<commentId>] (or its legacy form)
  const [initialLink] = useState(() => {
    const url = new URL(legacyTo ?? `${location.pathname}${location.search}`, window.location.origin)
    const v = parsePath(url.pathname).videoId
    const c = url.searchParams.get('c')
    return { v, c: v && c ? c : null }
  })
  const route = parsePath(location.pathname)
  const activeNav = route.nav
  const [commentVideo,    setCommentVideo]    = useState(() => (initialLink.c ? { id: initialLink.v } : null))
  const [highlightCommentId, setHighlightCommentId] = useState(initialLink.c)
  const [feedKey,         setFeedKey]         = useState(0)
  const [mobileLoginOpen, setMobileLoginOpen] = useState(false)
  const [mobileSearchOpen, setMobileSearchOpen] = useState(false)
  const [jumpIndex,       setJumpIndex]       = useState(0)
  const [muted,           setMuted]           = useState(true)
  const [libraryPlaying,  setLibraryPlaying]  = useState(false)
  const [deepLinkId,      setDeepLinkId]      = useState(initialLink.v)
  const [deepLinkStartAt, setDeepLinkStartAt] = useState(null)

  useNotificationStream()
  useLocaleSync()

  // A session notice from the auth context becomes the banner; the effect clears it at the source
  const [shownNotice, setShownNotice] = useState(null)
  if (sessionNotice !== shownNotice) {
    setShownNotice(sessionNotice)
    if (sessionNotice) setMessage({ text: sessionNotice, type: 'error' })
  }

  useEffect(() => {
    if (!sessionNotice) return
    clearSessionNotice()
    const timer = setTimeout(() => setMessage(null), 5000)
    return () => clearTimeout(timer)
  }, [sessionNotice, clearSessionNotice])

  function showComments(video) {
    setHighlightCommentId(null)
    setCommentVideo(video)
  }

  function closeComments() {
    setCommentVideo(null)
    setHighlightCommentId(null)
    // Drop ?c=<commentId> once the panel is closed, so a reload does not reopen it
    if (location.search) navigate(location.pathname, { replace: true })
  }

  // Back/forward onto /v/<id> reopens the feed on that video (pushes/replaces set the deep link themselves)
  // (adjusted during render, like the session notice above, so the feed mounts with the link already set)
  const [seenKey, setSeenKey] = useState(location.key)
  // Last screen that is not the Report page, whatever moved there (nav, Back, a link): Report auto-detects it
  const [lastScreen, setLastScreen] = useState(() => (activeNav === 'report' ? null : { nav: activeNav, path: location.pathname }))
  if (activeNav !== 'report' && lastScreen?.path !== location.pathname) setLastScreen({ nav: activeNav, path: location.pathname })
  if (seenKey !== location.key) {
    setSeenKey(location.key)
    if (navType === 'POP' && route.videoId) {
      setDeepLinkId(route.videoId)
      setDeepLinkStartAt(null)
      setFeedKey(k => k + 1)
    }
  }

  // The feed reports the video on screen: the address bar follows it without a history entry per swipe
  function handleActiveVideo(video) {
    if (video?.id == null || route.videoId === String(video.id)) return
    navigate(pathFor('home', { videoId: video.id }), { replace: true })
  }

  function openFeedAt(id) {
    setDeepLinkId(String(id))
    setFeedKey(k => k + 1)
    navigate(pathFor('home', { videoId: id }))
  }

  // Desktop keeps the docked chat open next to the player; the mobile sheet would cover the video, so it closes
  function openChatVideo(video) {
    if (window.matchMedia?.('(max-width: 768px)').matches) setChatOpen(false)
    openFeedAt(video.id)
  }

  // Notification click: jump to the video, open its comments and highlight the comment
  function openNotification(n) {
    const nav = notificationNav(n, reporter, user?.isAdmin)
    if (nav) {
      // A failed job opens Admin → Scheduled jobs, where its run history shows the error
      goNav(nav, n.type === 'JOB_FAILED' ? { adminTab: 'SCHEDULED_JOBS' } : undefined)
      return
    }
    if (n?.type === 'REPORT_CLOSED') return
    if (!n?.videoId) return
    if (n.type === 'SUGGESTION_LIVE') {
      playVideo(n.videoId)
      return
    }
    setDeepLinkStartAt(null)
    setHighlightCommentId(n.commentId ? String(n.commentId) : null)
    setCommentVideo({ id: String(n.videoId) })
    openFeedAt(n.videoId)
  }

  // Jump to a video in the home feed (no comment panel)
  function playVideo(id, opts) {
    setSuggestOpen(false)
    setDeepLinkStartAt(opts?.startAt > 0 ? opts.startAt : null)
    openFeedAt(id)
  }

  function goNav(key, opts) {
    // Home while already on the feed keeps the current video (and its /v/<id> URL)
    if (key === 'home' && activeNav === 'home') return
    const to = pathFor(key, opts)
    // Clicking the page already open adds no history entry
    if (to !== location.pathname) navigate(to)
  }

  function openDonate(tab) {
    setDonateNonce(n => n + 1)
    goNav('donate', { donateTab: tab })
  }

  // "+" button: users suggest a video; admins go straight to the Import tab
  function handleFab() {
    if (user?.isAdmin) goNav('admin', { adminTab: 'IMPORT_VIDEO' })
    else setSuggestOpen(true)
  }

  // Player back button: undo the step that opened it (card list or collection); a shared link has none, so go to the collection
  function closeCollectionPlayer() {
    if (window.history.state?.idx > 0) navigate(-1)
    else navigate(pathFor('library', { collectionId: route.collectionId }), { replace: true })
  }

  function showMsg(text, type = 'error') {
    setMessage({ text, type })
    setTimeout(() => setMessage(null), 5000)
  }

  function handleExploreNavigate(index) {
    setJumpIndex(index)
    goNav('home')
  }

  const mobileMenu = [
    { key: 'suggest',  icon: 'add',                  labelKey: 'suggestVideo', onSelect: handleFab },
    ...(paymentsEnabled ? [{ key: 'donate', icon: 'volunteer_activism', labelKey: 'navDonate', onSelect: () => openDonate('donate') }] : []),
    ...(user?.isAdmin ? [{ key: 'admin', icon: 'admin_panel_settings', labelKey: 'navAdmin', onSelect: () => goNav('admin') }] : []),
    ...(reporter ? [{ key: 'report', icon: 'bug_report', labelKey: 'navReport', onSelect: () => goNav('report') }] : []),
    { key: 'settings', icon: 'settings',             labelKey: 'navSettings',  onSelect: () => goNav('settings') },
  ]
  const isHome = activeNav === 'home'
  // A reel is on screen (Home feed or a Library player): the video runs up behind a transparent header
  const reelMode = isHome || (activeNav === 'library' && libraryPlaying)
  const mobileTitle = isHome ? t('forYou') : t([...SIDE_NAV, REPORT_NAV].find(n => n.key === activeNav)?.labelKey ?? 'forYou')

  function renderMobileNavItem(item) {
    const active = activeNav === item.key
    return (
      <button
        key={item.key}
        className="mobile-nav-tab"
        aria-current={active ? 'page' : undefined}
        onClick={() => goNav(item.key)}
        aria-label={t(item.labelKey)}
        title={t(item.labelKey)}
        style={{ color: active ? 'var(--accent-cyan)' : 'var(--text-muted)' }}
      >
        <span className="material-symbols-outlined" aria-hidden="true" style={{
          fontSize: 26,
          fontVariationSettings: active ? "'FILL' 1, 'wght' 400, 'GRAD' 0, 'opsz' 24" : undefined,
        }}>
          {item.icon}
        </span>
      </button>
    )
  }

  if (legacyTo) return <Navigate to={legacyTo} replace />

  return (
    <>
      <ActivityBar />
      <UpdateBanner />
      <MagicLinkHandler
        onMfaRequired={data => setMfaModal({ show: true, pendingData: data })}
        onError={txt => showMsg(txt)}
      />

      {/* ── Top Header ── (transparent on Home so the reel can run up behind it) */}
      <header className={reelMode ? 'topnav-overlay' : undefined} style={{
        position: 'fixed', top: 0, left: 0, right: 0,
        height: 'var(--topnav-h)', zIndex: 50,
        background: reelMode ? 'transparent' : 'var(--bg)',
        borderBottom: reelMode ? '1px solid transparent' : '1px solid var(--border)',
        display: 'flex', alignItems: 'center',
        justifyContent: 'space-between',
        padding: '0 24px', gap: 16,
      }}>
        {/* Brand (hidden on mobile) */}
        <div className="topnav-brand" style={{
          fontFamily: 'var(--font-brand)', fontWeight: 'var(--font-brand-weight)',
          fontSize: 24, letterSpacing: 0.5,
          color: 'var(--text)',
          userSelect: 'none',
          minWidth: 180, whiteSpace: 'nowrap',
        }}>
          FUNNY MOVIES
          {isStaging && (
            <span className="env-badge" data-testid="env-badge">STAGING</span>
          )}
        </div>

        {/* Mobile title — current section centered (desktop hidden via CSS) */}
        <span className="mobile-title">{mobileTitle}</span>

        {/* Right — auth controls */}
        <div style={{ display: 'flex', alignItems: 'center', gap: 8, minWidth: 180, justifyContent: 'flex-end' }}>
          {isHome && (
            <button
              className={`icon-btn${mobileSearchOpen ? ' active' : ''}`}
              onClick={() => setMobileSearchOpen(v => !v)}
              title={t('searchVideos')}
              style={mobileSearchOpen ? { color: 'var(--accent-cyan)', background: 'var(--accent-cyan-dim)' } : undefined}
            >
              <span className="material-symbols-outlined" style={{ fontSize: 20 }}>search</span>
            </button>
          )}
          {!isLoggedIn ? (
            <LoginForm onMfaRequired={data => setMfaModal({ show: true, pendingData: data })} />
          ) : (
            <>
              {chatEnabled && (
                <button className="icon-btn" onClick={() => setChatOpen(true)} title={t('aiChat:open')} aria-label={t('aiChat:open')}>
                  <span className="material-symbols-outlined" style={{ fontSize: 20 }}>smart_toy</span>
                </button>
              )}
              <NotificationBell onOpenNotification={openNotification} />
              <PremiumBadge premiumUntil={user?.premiumUntil} />
              <button className="icon-btn" onClick={() => setProfileOpen(true)} title={t('profile')}>
                <span className="material-symbols-outlined" style={{ fontSize: 20 }}>person</span>
              </button>
              <button className="icon-btn" onClick={logout} title={t('common:logout')} style={{ color: '#ff6b6b' }}>
                <span className="material-symbols-outlined" style={{ fontSize: 20 }}>logout</span>
              </button>
            </>
          )}
          <LanguageSwitcher />
          <button className="icon-btn" onClick={toggleTheme} title={t('toggleTheme')}>
            <span className="material-symbols-outlined" style={{ fontSize: 20 }}>
              {theme === 'dark' ? 'dark_mode' : 'light_mode'}
            </span>
          </button>
        </div>
      </header>

      <div className="mobile-video-overlay-controls">
        <button
          className={`icon-btn mobile-overlay-icon${mobileSearchOpen ? ' active' : ''}`}
          onClick={() => setMobileSearchOpen(v => !v)}
          title={t('search')}
        >
          <span className="material-symbols-outlined" style={{ fontSize: 20 }}>search</span>
        </button>
        {!isLoggedIn ? (
          <>
            <button
              className={`icon-btn mobile-overlay-icon${mobileLoginOpen ? ' active' : ''}`}
              onClick={() => setMobileLoginOpen(v => !v)}
              title={t('common:login')}
            >
              <span className="material-symbols-outlined" style={{ fontSize: 20 }}>person</span>
            </button>
            {mobileLoginOpen && (
              <div className="mobile-login-popover">
                <LoginForm
                  onMfaRequired={data => setMfaModal({ show: true, pendingData: data })}
                />
              </div>
            )}
          </>
        ) : (
            <>
                  {chatEnabled && (
                    <button className="icon-btn mobile-overlay-icon" onClick={() => setChatOpen(true)} title={t('aiChat:open')} aria-label={t('aiChat:open')}>
                      <span className="material-symbols-outlined" style={{ fontSize: 20 }}>smart_toy</span>
                    </button>
                  )}
                  <NotificationBell overlay onOpenNotification={openNotification} />
                  <button
                    className="icon-btn mobile-overlay-icon"
                    onClick={() => setProfileOpen(true)}
                    title={t('profile')}
                  >
                    <span className="material-symbols-outlined" style={{ fontSize: 20 }}>person</span>
                  </button>

                <button className="icon-btn" onClick={logout} title={t('common:logout')} style={{ color: '#ff6b6b' }}>
                    <span className="material-symbols-outlined" style={{ fontSize: 20 }}>logout</span>
                </button>
            </>
        )}
      </div>

      {/* ── Side Nav (desktop) ── */}
      <aside className="desktop-sidenav" style={{
        position: 'fixed', left: 0,
        top: 'var(--topnav-h)', bottom: 0,
        width: 'var(--sidenav-w)', zIndex: 40,
        background: 'var(--bg-surface)',
        borderRight: '1px solid var(--border)',
        display: 'flex', flexDirection: 'column',
        alignItems: 'center',
        paddingTop: 8, paddingBottom: 16,
      }}>
        {SIDE_NAV.filter(item => (!item.requiresAdmin || user?.isAdmin) && (item.key !== 'donate' || paymentsEnabled)).map(item => (
          <button
            key={item.key}
            className={`sidenav-item${activeNav === item.key ? ' active' : ''}`}
            onClick={() => goNav(item.key)}
          >
            <span className="material-symbols-outlined" style={{
              fontSize: 22,
              fontVariationSettings: activeNav === item.key
                ? "'FILL' 1, 'wght' 400, 'GRAD' 0, 'opsz' 24"
                : undefined,
            }}>
              {item.icon}
            </span>
            <span>{t(item.labelKey)}</span>
          </button>
        ))}
        {reporter && (
          <button
            className={`sidenav-item${activeNav === 'report' ? ' active' : ''}`}
            style={{ marginTop: 'auto' }}
            onClick={() => goNav('report')}
          >
            <span className="material-symbols-outlined" style={{ fontSize: 22 }}>{REPORT_NAV.icon}</span>
            <span>{t(REPORT_NAV.labelKey)}</span>
          </button>
        )}
        <button
          className={`sidenav-item${activeNav === 'settings' ? ' active' : ''}`}
          style={reporter ? undefined : { marginTop: 'auto' }}
          onClick={() => goNav('settings')}
        >
          <span className="material-symbols-outlined" style={{ fontSize: 22 }}>settings</span>
          <span>{t('navSettings')}</span>
        </button>
      </aside>

      {/* ── Global message banner ── */}
      {message && (
        <div className="global-message-banner" style={{
          position: 'fixed',
          top: 'var(--topnav-h)',
          left: 'var(--sidenav-w)', right: 0,
          zIndex: 45,
          background: message.type === 'error' ? '#b92902' : '#006970',
          color: 'white', padding: '10px 20px',
          textAlign: 'center', fontSize: 13, fontWeight: 500,
          animation: 'slideUp 0.2s ease',
        }}>
          {message.text}
        </div>
      )}

      {/* ── Main Content ── */}
      <main className={`main-content${reelMode ? ' main-reel' : ''}`} style={{
        marginLeft: 'var(--sidenav-w)',
        marginTop: reelMode ? 0 : 'var(--topnav-h)',
        height: reelMode ? '100vh' : 'calc(100vh - var(--topnav-h))',
        overflow: SCROLL_NAVS.includes(activeNav) ? 'auto' : 'hidden',
        display: SCROLL_NAVS.includes(activeNav) ? 'block' : 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        background: 'var(--bg)',
      }}>
        {activeNav === 'explore' ? (
          <ExploreView onNavigateToVideo={handleExploreNavigate} />
        ) : activeNav === 'admin' && user?.isAdmin ? (
          <AdminView tab={route.adminTab} onTabChange={tab => navigate(pathFor('admin', { adminTab: tab }))} />
        ) : activeNav === 'report' && reporter ? (
          <ReportPage fromPage={lastScreen?.nav} fromPath={lastScreen?.path} />
        ) : activeNav === 'settings' && isLoggedIn ? (
          <SettingsPage onBuyPremium={paymentsEnabled ? () => openDonate('premium') : undefined} />
        ) : activeNav === 'donate' ? (
          <DonatePage
            key={`donate-${donateNonce}`}
            tab={route.donateTab}
            onTabChange={tab => navigate(pathFor('donate', { donateTab: tab }), { replace: true })}
          />
        ) : activeNav === 'settings' && !isLoggedIn ? (
          <ComingSoon page="settings" />
        ) : activeNav === 'library' ? (
          <LibraryView
            collectionId={route.collectionId}
            onOpenCollection={id => navigate(pathFor('library', { collectionId: id }))}
            playing={route.collectionPlay ? { collectionId: route.collectionId, videoId: route.collectionVideoId } : null}
            onPlay={(id, videoId) => navigate(pathFor('library', { collectionId: id, videoId, play: true }))}
            onPlayerBack={closeCollectionPlayer}
            onPlayingVideoChange={video => {
              if (String(video.id) !== route.collectionVideoId) {
                navigate(pathFor('library', { collectionId: route.collectionId, videoId: video.id }), { replace: true })
              }
            }}
            muted={muted}
            onMutedChange={setMuted}
            onShowComments={showComments}
            onPlayerChange={setLibraryPlaying}
          />
        ) : activeNav === 'history' ? (
          <HistoryView onPlayVideo={playVideo} />
        ) : activeNav !== 'home' ? (
          <ComingSoon page={activeNav} />
        ) : (
          <PublicFeed
            key={`public-${feedKey}`}
            category={null}
            initialIndex={jumpIndex}
            deepLinkId={deepLinkId}
            deepLinkStartAt={deepLinkStartAt}
            onDeepLinkResolved={() => { setDeepLinkId(null); setDeepLinkStartAt(null) }}
            onActiveVideoChange={handleActiveVideo}
            muted={muted}
            onMutedChange={setMuted}
            mobileSearchOpen={mobileSearchOpen}
            onCloseMobileSearch={() => setMobileSearchOpen(false)}
            onShowComments={showComments}
            onDeleteVideo={v => setDeleteModal({ show: true, video: v })}
            currentUser={user}
          />
        )}
      </main>

      {/* ── Mobile Bottom Nav ── */}
      <nav className="mobile-nav" style={{
        position: 'fixed', bottom: 0, left: 0, right: 0,
        height: 64, zIndex: 50,
        background: theme === 'light' ? 'rgba(255,255,255,0.95)' : 'rgba(14,14,14,0.88)',
        backdropFilter: 'blur(20px)',
        borderTop: '1px solid var(--border)',
        justifyContent: 'space-around',
        alignItems: 'center', padding: '0 8px',
      }}>
        {MOBILE_NAV.map(renderMobileNavItem)}
        {!isLoggedIn && paymentsEnabled && renderMobileNavItem(GUEST_MOBILE_NAV)}
        {isLoggedIn && (
          <MobileNavMenu items={mobileMenu} active={['settings', 'admin', 'report', 'donate'].includes(activeNav)} />
        )}
      </nav>

      {/* ── FAB (desktop only, hidden on mobile via CSS) ── */}
      {isLoggedIn && (
        <button className="fab" onClick={handleFab} title={t('suggestVideo')}>
          <span className="material-symbols-outlined" style={{ fontSize: 26 }}>add</span>
        </button>
      )}

      {/* ── Modals ── */}
      <MFALoginModal
        show={mfaModal.show}
        pendingData={mfaModal.pendingData}
        onHide={() => setMfaModal({ show: false, pendingData: null })}
      />
      <ProfileModal    show={profileOpen}  onHide={() => setProfileOpen(false)} />
      {chatEnabled && chatOpen && (
        <AiChatPanel onClose={() => setChatOpen(false)} onOpenVideo={openChatVideo} />
      )}
      {suggestOpen && (
        <SuggestVideoModal
          onClose={() => setSuggestOpen(false)}
          onPlayVideo={playVideo}
          onOpenHistory={() => { setSuggestOpen(false); goNav('history') }}
        />
      )}
      <DeleteConfirmModal
        show={deleteModal.show}
        video={deleteModal.video}
        onHide={() => setDeleteModal({ show: false, video: null })}
      />

      {/* ── Comment panel ── */}
      {commentVideo && (
        <CommentPanel
          video={commentVideo}
          onClose={closeComments}
          highlightCommentId={highlightCommentId}
        />
      )}
    </>
  )
}
