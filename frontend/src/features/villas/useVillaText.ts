'use client';

import { useTranslation } from '../../shared/i18n/hooks';
import { amenityLabel, roomTypeLabel, villaDescriptionLabel, villaNameLabel } from './villaI18n';

/** Villa content (names, room types, amenities, descriptions) in the guest's language. See villaI18n.ts. */
export function useVillaText() {
  const { lang } = useTranslation();
  return {
    villaName: (name: string | null | undefined) => villaNameLabel(name, lang),
    roomType: (roomType: string | null | undefined) => roomTypeLabel(roomType, lang),
    amenity: (amenity: string | null | undefined) => amenityLabel(amenity, lang),
    description: (description: string | null | undefined) => villaDescriptionLabel(description, lang),
  };
}
