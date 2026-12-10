import { Suspense } from 'react';
import type { Metadata } from 'next';
import { Marcellus, Plus_Jakarta_Sans } from 'next/font/google';
import '../index.css';
import { Providers } from './providers';
import { Navbar } from '../shared/components/Navbar';
import { Footer } from '../shared/components/Footer';
import { AiChatWidget } from '../features/ai/AiChatWidget';
import { SpatialExperienceLayer } from '../shared/components/SpatialExperienceLayer';
import { PageTransitionShell } from '../shared/components/PageTransitionShell';

const marcellus = Marcellus({
  subsets: ['latin'],
  weight: ['400'],
  style: ['normal'],
  variable: '--font-serif-next',
});

const sansFont = Plus_Jakarta_Sans({
  subsets: ['latin', 'vietnamese'],
  weight: ['300', '400', '500', '600', '700'],
  style: ['normal', 'italic'],
  variable: '--font-sans-next',
});

const SITE_URL = (process.env.NEXT_PUBLIC_SITE_URL || 'https://nhu-villas.vercel.app').replace(/\/+$/, '');

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: {
    default: 'Nhu Villas | Private Luxury Villa Retreats',
    template: '%s | Nhu Villas',
  },
  description:
    'Nhu Villas is a private luxury villa retreat for quiet stays, refined hospitality, and direct villa booking.',
  alternates: {
    canonical: '/',
  },
  openGraph: {
    title: 'Nhu Villas | Private Luxury Villa Retreats',
    description:
      'Private pool villas, calm architecture, and refined hospitality for direct luxury stays.',
    url: SITE_URL,
    siteName: 'Nhu Villas',
    images: [
      {
        url: '/images/nhu-hero-villa-4k.webp',
        width: 1600,
        height: 900,
        alt: 'Nhu Villas private pool villa at golden hour',
      },
    ],
    locale: 'en_US',
    type: 'website',
  },
  twitter: {
    card: 'summary_large_image',
    title: 'Nhu Villas | Private Luxury Villa Retreats',
    description:
      'Private pool villas, calm architecture, and refined hospitality for direct luxury stays.',
    images: ['/images/nhu-hero-villa-4k.webp'],
  },
  robots: {
    index: true,
    follow: true,
  },
};

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  return (
    <html lang="en" suppressHydrationWarning>
      <body suppressHydrationWarning className={`bg-brand-paper min-h-screen text-brand-ink selection:bg-brand-sage selection:text-brand-white overflow-x-hidden ${marcellus.variable} ${sansFont.variable}`}>
        <a href="#main-content" className="sr-only focus:not-sr-only focus:fixed focus:top-4 focus:left-4 focus:z-[100] focus:px-6 focus:py-3 focus:bg-brand-white focus:text-brand-ink focus:text-sm focus:rounded focus:shadow-lg">
          Skip to main content
        </a>
        <Providers>
          <SpatialExperienceLayer />
          <Suspense fallback={null}>
            <Navbar />
          </Suspense>
          <main id="main-content" className="min-h-screen bg-brand-sand">
            <PageTransitionShell>{children}</PageTransitionShell>
          </main>
          <Footer />
          <AiChatWidget />
        </Providers>
      </body>
    </html>
  );
}
