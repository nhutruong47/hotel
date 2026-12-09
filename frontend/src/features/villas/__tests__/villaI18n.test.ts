import { describe, expect, it } from 'vitest';
import { fallbackVillas } from '../villaFallbacks';
import { amenityLabel, roomTypeLabel, villaDescriptionLabel, villaNameLabel } from '../villaI18n';

// What DataInitializer seeds (backend/src/main/java/com/hsf/hotel/config/DataInitializer.java).
const SEEDED_ROOM_TYPES = ['Pool Villa', 'Family Villa', 'Residence', 'Signature', 'Pavilion'];
const SEEDED_AMENITIES = [
  'Private pool', 'Infinity pool', 'Breakfast', 'Wi-Fi', 'Garden', 'Terrace',
  'Concierge', 'Airport transfer', 'Spa', 'Kitchen',
];
const SEEDED_DESCRIPTION =
  'A one-bedroom garden villa with a private heated pool, shaded stone terrace, and open-air living room overlooking pine valleys.';

describe('villa content in the guest language', () => {
  it('leaves English untouched', () => {
    expect(villaNameLabel('Garden Pool Villa', 'en')).toBe('Garden Pool Villa');
    expect(roomTypeLabel('Pool Villa', 'en')).toBe('Pool Villa');
    expect(amenityLabel('Private pool', 'en')).toBe('Private pool');
    expect(villaDescriptionLabel(SEEDED_DESCRIPTION, 'en')).toBe(SEEDED_DESCRIPTION);
  });

  it('translates every seeded room type and amenity into Vietnamese', () => {
    for (const roomType of SEEDED_ROOM_TYPES) {
      expect(roomTypeLabel(roomType, 'vi'), roomType).not.toBe(roomType);
    }
    for (const amenity of SEEDED_AMENITIES.filter((a) => !['Wi-Fi', 'Spa'].includes(a))) {
      expect(amenityLabel(amenity, 'vi'), amenity).not.toBe(amenity);
    }
    expect(villaDescriptionLabel(SEEDED_DESCRIPTION, 'vi')).toMatch(/^Biệt thự một phòng ngủ/);
  });

  it('translates every offline fallback villa', () => {
    for (const villa of fallbackVillas) {
      expect(villaNameLabel(villa.name, 'vi'), villa.name).not.toBe(villa.name);
      expect(roomTypeLabel(villa.roomType, 'vi'), villa.roomType).not.toBe(villa.roomType);
      expect(villaDescriptionLabel(villa.description, 'vi'), villa.description).not.toBe(villa.description);
      for (const amenity of villa.amenities) {
        expect(amenityLabel(amenity.name, 'vi'), amenity.name).not.toBe(amenity.name);
      }
    }
  });

  it('shows unknown content exactly as stored instead of guessing', () => {
    expect(villaNameLabel('Lakeside Cabin', 'vi')).toBe('Lakeside Cabin');
    expect(amenityLabel('Sauna', 'vi')).toBe('Sauna');
    expect(villaDescriptionLabel('An edited description.', 'vi')).toBe('An edited description.');
    expect(roomTypeLabel('', 'vi')).toBe('');
    expect(roomTypeLabel(undefined, 'vi')).toBe('');
  });

  it('ignores surrounding whitespace and inherited object keys', () => {
    expect(amenityLabel('  Private pool ', 'vi')).toBe('Hồ bơi riêng');
    expect(amenityLabel('toString', 'vi')).toBe('toString');
    expect(villaNameLabel('constructor', 'vi')).toBe('constructor');
  });
});
