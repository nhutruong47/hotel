'use client';

import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api, API_PATHS, ApiError } from '../../shared/api/client';
import { useTranslation, type TranslationKey } from '../../shared/i18n/hooks';
import { formatDate, interpolate } from '../../shared/i18n/format';
import { apiErrorMessage } from '../../shared/i18n/apiErrors';

type Profile = {
  id: number;
  username: string;
  email: string;
  fullName: string;
  role: string;
  avatarFilename?: string | null;
  avatarUrl?: string | null;
  emailVerified?: boolean;
  phone?: string | null;
  dateOfBirth?: string | null;
  gender?: string | null;
  nationality?: string | null;
  emergencyContactName?: string | null;
  emergencyContactPhone?: string | null;
  emergencyContactRelation?: string | null;
  createdAt?: string;
};

type PasswordState = {
  currentPassword: string;
  newPassword: string;
  confirmPassword: string;
};

function readFileAsDataUrl(file: File): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(typeof reader.result === 'string' ? reader.result : '');
    reader.onerror = () => reject(reader.error ?? new Error('Failed to read file'));
    reader.readAsDataURL(file);
  });
}

function SectionCard({ title, description, children }: { title: string; description?: string; children: React.ReactNode }) {
  return (
    <div className="rounded-2xl bg-brand-paper p-6 shadow-[0_4px_24px_rgba(32,52,43,0.07)] sm:p-8">
      <div className="mb-6 border-b border-brand-ink/6 pb-5">
        <h2 className="text-xl font-semibold text-brand-charcoal">{title}</h2>
        {description && <p className="mt-1 text-sm text-brand-ink/60">{description}</p>}
      </div>
      {children}
    </div>
  );
}

function FormField({ label, children, hint }: { label: string; children: React.ReactNode; hint?: string }) {
  return (
    <label className="block">
      <span className="text-sm font-semibold text-brand-charcoal">{label}</span>
      {children}
      {hint && <p className="mt-1.5 text-xs text-brand-ink/50">{hint}</p>}
    </label>
  );
}

// Stored values stay in English (what the API already holds); only the labels are translated.
const NATIONALITIES: Array<{ value: string; key: TranslationKey }> = [
  { value: 'Viet Nam', key: 'account.profilePage.nationalities.vn' },
  { value: 'United States', key: 'account.profilePage.nationalities.us' },
  { value: 'United Kingdom', key: 'account.profilePage.nationalities.uk' },
  { value: 'Australia', key: 'account.profilePage.nationalities.au' },
  { value: 'Canada', key: 'account.profilePage.nationalities.ca' },
  { value: 'Japan', key: 'account.profilePage.nationalities.jp' },
  { value: 'South Korea', key: 'account.profilePage.nationalities.kr' },
  { value: 'China', key: 'account.profilePage.nationalities.cn' },
  { value: 'Singapore', key: 'account.profilePage.nationalities.sg' },
  { value: 'Other', key: 'account.profilePage.nationalities.other' },
];

const RELATIONS: Array<{ value: string; key: TranslationKey }> = [
  { value: 'Spouse', key: 'account.profilePage.relations.spouse' },
  { value: 'Parent', key: 'account.profilePage.relations.parent' },
  { value: 'Sibling', key: 'account.profilePage.relations.sibling' },
  { value: 'Friend', key: 'account.profilePage.relations.friend' },
  { value: 'Other', key: 'account.profilePage.relations.other' },
];

/** Problems found in the browser before the request is sent. */
type PasswordProblem = 'validation.passwordReq' | 'validation.passwordMin' | 'validation.passwordMismatch';

const inputCls = 'mt-2 h-12 w-full rounded-full border border-brand-stone bg-brand-white px-5 text-sm text-brand-charcoal placeholder:text-brand-ink/40 focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest transition-colors';
const selectCls = 'mt-2 h-12 w-full rounded-full border border-brand-stone bg-brand-white px-5 text-sm text-brand-charcoal focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest transition-colors';

export function ProfilePage() {
  const queryClient = useQueryClient();
  const { t, lang } = useTranslation();

  const profileQuery = useQuery({
    queryKey: ['profile'],
    queryFn: () => api.get<Profile>(API_PATHS.profile),
    retry: false,
  });

  const profile = profileQuery.data;

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [dateOfBirth, setDateOfBirth] = useState('');
  const [gender, setGender] = useState('');
  const [nationality, setNationality] = useState('');
  
  const [emergencyContactName, setEmergencyContactName] = useState('');
  const [emergencyContactPhone, setEmergencyContactPhone] = useState('');
  const [emergencyContactRelation, setEmergencyContactRelation] = useState('');

  const [avatarFile, setAvatarFile] = useState<File | null>(null);
  const [avatarPreview, setAvatarPreview] = useState<string | null>(null);
  // Results are kept as data (not sentences) and translated on render, so a VI/EN switch follows.
  const [saveResult, setSaveResult] = useState<{ ok: true } | { error: unknown } | null>(null);

  const [pwState, setPwState] = useState<PasswordState>({ currentPassword: '', newPassword: '', confirmPassword: '' });
  const [pwError, setPwError] = useState<{ problem: PasswordProblem } | { error: unknown } | null>(null);
  const [pwOk, setPwOk] = useState(false);

  useEffect(() => {
    if (profile) {
      setFullName(profile.fullName ?? '');
      setEmail(profile.email ?? '');
      setPhone(profile.phone ?? '');
      setDateOfBirth(profile.dateOfBirth ?? '');
      setGender(profile.gender ?? '');
      setNationality(profile.nationality ?? '');
      setEmergencyContactName(profile.emergencyContactName ?? '');
      setEmergencyContactPhone(profile.emergencyContactPhone ?? '');
      setEmergencyContactRelation(profile.emergencyContactRelation ?? '');
    }
  }, [profile]);

  const avatarUrl = useMemo(() => {
    if (avatarPreview) return avatarPreview;
    if (!profile?.avatarFilename) return null;
    return `/uploads/${profile.avatarFilename}`;
  }, [avatarPreview, profile?.avatarFilename]);

  const displayName = profile?.fullName || profile?.username || '';

  const updateMutation = useMutation<Profile, ApiError, FormData>({
    mutationFn: (fd) => api.put<Profile>(API_PATHS.profile, undefined, { body: fd }),
    onSuccess: (data) => {
      setSaveResult({ ok: true });
      setAvatarFile(null);
      setAvatarPreview(null);
      queryClient.setQueryData(['profile'], data);
      queryClient.invalidateQueries({ queryKey: ['session'] });
      setTimeout(() => setSaveResult(null), 4000);
    },
    onError: (err) => setSaveResult({ error: err }),
  });

  const pwMutation = useMutation<{ message: string }, ApiError, PasswordState>({
    mutationFn: (payload) => api.put<{ message: string }>(API_PATHS.profilePassword, payload),
    onSuccess: () => {
      setPwError(null);
      setPwOk(true);
      setPwState({ currentPassword: '', newPassword: '', confirmPassword: '' });
      setTimeout(() => setPwOk(false), 4000);
    },
    onError: (err) => {
      setPwOk(false);
      setPwError({ error: err });
    },
  });

  function handleAvatarChange(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) { setAvatarFile(null); setAvatarPreview(null); return; }
    setAvatarFile(file);
    readFileAsDataUrl(file).then(setAvatarPreview).catch(() => setAvatarPreview(null));
  }

  function handleSave(e: React.FormEvent) {
    e.preventDefault();
    setSaveResult(null);
    if (!profile) return;
    const fd = new FormData();
    fd.append('fullName', fullName);
    fd.append('email', email);
    fd.append('phone', phone);
    fd.append('dateOfBirth', dateOfBirth);
    fd.append('gender', gender);
    fd.append('nationality', nationality);
    fd.append('emergencyContactName', emergencyContactName);
    fd.append('emergencyContactPhone', emergencyContactPhone);
    fd.append('emergencyContactRelation', emergencyContactRelation);
    if (avatarFile) fd.append('avatar', avatarFile);
    updateMutation.mutate(fd);
  }

  function handlePasswordSave(e: React.FormEvent) {
    e.preventDefault();
    setPwError(null); setPwOk(false);
    if (!pwState.currentPassword || !pwState.newPassword) {
      setPwError({ problem: 'validation.passwordReq' }); return;
    }
    if (pwState.newPassword.length < 8) {
      setPwError({ problem: 'validation.passwordMin' }); return;
    }
    if (pwState.newPassword !== pwState.confirmPassword) {
      setPwError({ problem: 'validation.passwordMismatch' }); return;
    }
    pwMutation.mutate(pwState);
  }

  if (profileQuery.isLoading || !profile) {
    return (
      <div className="space-y-4">
        {[1, 2].map((i) => (
          <div key={i} className="h-64 animate-pulse rounded-2xl bg-brand-paper" />
        ))}
      </div>
    );
  }

  return (
    <div>
      <div className="mb-7">
        <p className="text-xs font-semibold uppercase tracking-[0.22em] text-brand-sage">{t('profile.subtitle')}</p>
        <h1 className="mt-2 text-4xl text-brand-charcoal sm:text-5xl">{t('profile.title')}</h1>
      </div>

      <div className="space-y-6">
        {/* ── Personal information ── */}
        <form onSubmit={handleSave}>
          <SectionCard
            title={t('account.profilePage.personalTitle')}
            description={t('account.profilePage.personalDesc')}
          >
            {/* Avatar row */}
            <div className="mb-6 flex items-center gap-5">
              <div className="shrink-0">
                {avatarUrl ? (
                  <img src={avatarUrl} alt={t('account.profilePage.avatarAlt')} className="h-20 w-20 rounded-full object-cover ring-2 ring-brand-forest/25"  loading="lazy" decoding="async" />
                ) : (
                  <div className="flex h-20 w-20 items-center justify-center rounded-full bg-brand-forest text-3xl font-semibold text-brand-white">
                    {displayName[0]?.toUpperCase() || 'U'}
                  </div>
                )}
              </div>
              <div>
                <p className="text-sm font-semibold text-brand-charcoal">{displayName}</p>
                <p className="text-xs text-brand-ink/50">
                  {profile.role === 'ADMIN'
                    ? t('account.profilePage.roleAdmin')
                    : profile.role === 'MANAGER'
                      ? (lang === 'vi' ? 'Quản lý' : 'Manager')
                      : profile.role === 'STAFF'
                        ? (lang === 'vi' ? 'Nhân viên' : 'Staff')
                        : t('account.profilePage.roleGuest')}
                </p>
                <label className="mt-3 inline-flex cursor-pointer items-center gap-2 rounded-full border border-brand-stone px-4 py-2 text-xs font-semibold uppercase tracking-[0.12em] text-brand-ink transition hover:bg-brand-ink/5">
                  <svg xmlns="http://www.w3.org/2000/svg" width="12" height="12" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" x2="12" y1="3" y2="15"/></svg>
                  {t('account.profilePage.changePhoto')}
                  <input type="file" accept="image/*" onChange={handleAvatarChange} className="sr-only" />
                </label>
              </div>
            </div>

            <div className="grid gap-5 sm:grid-cols-2">
              <FormField label={t('profile.name')}>
                <input value={fullName} onChange={(e) => setFullName(e.target.value)} required className={inputCls} placeholder={t('account.profilePage.namePlaceholder')} />
              </FormField>
              <FormField label={t('profile.email')} hint={profile.emailVerified === false ? t('account.profilePage.emailUnverifiedHint') : undefined}>
                <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required className={inputCls} placeholder={t('account.profilePage.emailPlaceholder')} />
              </FormField>
              <FormField label={t('profile.phone')}>
                <input type="tel" value={phone} onChange={(e) => setPhone(e.target.value)} className={inputCls} placeholder="+84 90 123 4567" />
              </FormField>
              <FormField label={t('account.profilePage.dateOfBirth')}>
                <input type="date" value={dateOfBirth} onChange={(e) => setDateOfBirth(e.target.value)} className={inputCls} />
              </FormField>
              <FormField label={t('account.profilePage.gender')}>
                <select value={gender} onChange={(e) => setGender(e.target.value)} className={selectCls}>
                  <option value="">{t('account.profilePage.genderUnset')}</option>
                  <option value="male">{t('account.profilePage.genderMale')}</option>
                  <option value="female">{t('account.profilePage.genderFemale')}</option>
                  <option value="other">{t('account.profilePage.genderOther')}</option>
                </select>
              </FormField>
              <FormField label={t('account.profilePage.nationality')}>
                <select value={nationality} onChange={(e) => setNationality(e.target.value)} className={selectCls}>
                  <option value="">{t('account.profilePage.nationalityUnset')}</option>
                  {NATIONALITIES.map((n) => (
                    <option key={n.value} value={n.value}>{t(n.key)}</option>
                  ))}
                  {nationality && !NATIONALITIES.some((n) => n.value === nationality) ? (
                    <option value={nationality}>{nationality}</option>
                  ) : null}
                </select>
              </FormField>
            </div>

            <div className="mt-8 mb-6 border-b border-brand-ink/6 pb-4">
              <h3 className="text-lg font-semibold text-brand-charcoal">{t('account.profilePage.emergencyTitle')}</h3>
              <p className="mt-1 text-sm text-brand-ink/60">{t('account.profilePage.emergencyDesc')}</p>
            </div>
            <div className="grid gap-5 sm:grid-cols-2">
              <FormField label={t('account.profilePage.contactName')}>
                <input value={emergencyContactName} onChange={(e) => setEmergencyContactName(e.target.value)} className={inputCls} placeholder={t('account.profilePage.contactNamePlaceholder')} />
              </FormField>
              <FormField label={t('account.profilePage.contactPhone')}>
                <input type="tel" value={emergencyContactPhone} onChange={(e) => setEmergencyContactPhone(e.target.value)} className={inputCls} placeholder="+84 90 123 4567" />
              </FormField>
              <FormField label={t('account.profilePage.relationship')}>
                <select value={emergencyContactRelation} onChange={(e) => setEmergencyContactRelation(e.target.value)} className={selectCls}>
                  <option value="">{t('account.profilePage.relationUnset')}</option>
                  {RELATIONS.map((r) => (
                    <option key={r.value} value={r.value}>{t(r.key)}</option>
                  ))}
                  {emergencyContactRelation && !RELATIONS.some((r) => r.value === emergencyContactRelation) ? (
                    <option value={emergencyContactRelation}>{emergencyContactRelation}</option>
                  ) : null}
                </select>
              </FormField>
            </div>

            {saveResult && (
              <p
                data-testid="profile-save-result"
                role={'ok' in saveResult ? 'status' : 'alert'}
                className={`mt-5 rounded-[1rem] px-5 py-3.5 text-sm ${'ok' in saveResult ? 'bg-brand-forest/10 text-brand-forest' : 'bg-red-50 text-red-700'}`}
              >
                {'ok' in saveResult ? t('settings.profileUpdated') : apiErrorMessage(saveResult.error, lang, t)}
              </p>
            )}

            <div className="mt-6 flex items-center gap-3">
              <button
                type="submit"
                disabled={updateMutation.isPending}
                className="rounded-full bg-brand-forest px-7 py-3 text-xs font-semibold uppercase tracking-[0.14em] text-brand-white transition hover:bg-brand-forest-deep disabled:opacity-50"
              >
                {updateMutation.isPending ? t('account.profilePage.saving') : t('common.saveChanges')}
              </button>
              <p className="text-xs text-brand-ink/40">
                {t('account.profilePage.username')}: <span className="font-medium text-brand-ink/70">{profile.username}</span>
              </p>
            </div>
          </SectionCard>
        </form>

        {/* ── Security ── */}
        <form onSubmit={handlePasswordSave}>
          <SectionCard
            title={t('account.profilePage.securityTitle')}
            description={t('account.profilePage.securityDesc')}
          >
            <div className="grid gap-5 sm:grid-cols-3">
              <FormField label={t('settings.currentPassword')}>
                <input type="password" value={pwState.currentPassword} onChange={(e) => setPwState({ ...pwState, currentPassword: e.target.value })} autoComplete="current-password" className={inputCls} placeholder="••••••••" />
              </FormField>
              <FormField label={t('account.profilePage.newPassword')}>
                <input type="password" value={pwState.newPassword} onChange={(e) => setPwState({ ...pwState, newPassword: e.target.value })} autoComplete="new-password" className={inputCls} placeholder={t('account.profilePage.newPasswordPlaceholder')} />
              </FormField>
              <FormField label={t('account.profilePage.confirmPassword')}>
                <input type="password" value={pwState.confirmPassword} onChange={(e) => setPwState({ ...pwState, confirmPassword: e.target.value })} autoComplete="new-password" className={inputCls} placeholder={t('account.profilePage.confirmPlaceholder')} />
              </FormField>
            </div>

            {/* Password strength indicator */}
            {pwState.newPassword && (
              <div className="mt-4">
                <div className="flex gap-1">
                  {[
                    pwState.newPassword.length >= 8,
                    /[A-Z]/.test(pwState.newPassword),
                    /[0-9]/.test(pwState.newPassword),
                    /[^A-Za-z0-9]/.test(pwState.newPassword),
                  ].map((passed, i) => (
                    <div key={i} className={`h-1 flex-1 rounded-full transition-colors ${passed ? 'bg-brand-forest' : 'bg-brand-stone'}`} />
                  ))}
                </div>
                <p className="mt-1.5 text-xs text-brand-ink/50">
                  {interpolate(t('account.profilePage.strength'), {
                    n: [pwState.newPassword.length >= 8, /[A-Z]/.test(pwState.newPassword), /[0-9]/.test(pwState.newPassword), /[^A-Za-z0-9]/.test(pwState.newPassword)].filter(Boolean).length,
                  })}
                </p>
              </div>
            )}

            {pwError && (
              <p data-testid="password-error" role="alert" className="mt-4 rounded-[1rem] bg-red-50 px-5 py-3.5 text-sm text-red-700">
                {'problem' in pwError ? t(pwError.problem) : apiErrorMessage(pwError.error, lang, t)}
              </p>
            )}
            {pwOk && (
              <p data-testid="password-ok" role="status" className="mt-4 rounded-[1rem] bg-brand-forest/10 px-5 py-3.5 text-sm text-brand-forest">
                {t('settings.passwordUpdated')}
              </p>
            )}

            <button
              type="submit"
              disabled={pwMutation.isPending}
              className="mt-6 rounded-full bg-brand-forest px-7 py-3 text-xs font-semibold uppercase tracking-[0.14em] text-brand-white transition hover:bg-brand-forest-deep disabled:opacity-50"
            >
              {pwMutation.isPending ? t('account.profilePage.updating') : t('settings.updatePassword')}
            </button>
          </SectionCard>
        </form>

        {/* ── Account Info (read-only) ── */}
        <SectionCard title={t('account.profilePage.accountInfoTitle')}>
          <dl className="grid gap-4 sm:grid-cols-2">
            {[
              { label: t('account.profilePage.username'), value: profile.username },
              {
                label: t('profile.role'),
                value:
                  profile.role === 'ADMIN'
                    ? t('account.profilePage.roleAdmin')
                    : profile.role === 'MANAGER'
                      ? (lang === 'vi' ? 'Quản lý' : 'Manager')
                      : profile.role === 'STAFF'
                        ? (lang === 'vi' ? 'Nhân viên' : 'Staff')
                        : t('account.profilePage.roleGuest'),
              },
              { label: t('account.profilePage.emailStatus'), value: profile.emailVerified ? t('account.profilePage.emailVerified') : t('account.profilePage.emailNotVerified') },
              { label: t('profile.memberSince'), value: profile.createdAt ? formatDate(profile.createdAt, lang, { month: 'long', day: 'numeric', year: 'numeric' }) : '—' },
            ].map(({ label, value }) => (
              <div key={label}>
                <dt className="text-xs font-semibold uppercase tracking-[0.14em] text-brand-ink/40">{label}</dt>
                <dd className="mt-1 text-sm text-brand-charcoal">{value}</dd>
              </div>
            ))}
          </dl>
        </SectionCard>
      </div>
    </div>
  );
}
