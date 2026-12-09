import type { Lang } from '../../shared/settings/SettingsContext';

/**
 * Villa content arrives in English: names come from `getVillaTitle` (villasApi.ts),
 * room types, amenities and descriptions come from the database (DataInitializer)
 * or from `villaFallbacks.ts`. These tables hold the Vietnamese copy of that content,
 * keyed by the exact English source text.
 *
 * Pure functions (no React) so they can be unit-tested and used in filters; components
 * use the `useVillaText()` hook in useVillaText.ts.
 *
 * Rule: translate only text we know. Anything else (a villa or amenity an admin adds
 * later, an edited description) is shown exactly as stored, never guessed — the guest
 * sees correct English rather than a stale or wrong Vietnamese copy.
 */

const VI_VILLA_NAMES: Record<string, string> = {
  'Garden Pool Villa': 'Biệt thự Vườn có Hồ bơi',
  'Terrace Family Villa': 'Biệt thự Gia đình có Sân hiên',
  'Hillside Residence': 'Dinh thự Sườn Đồi',
  'Signature Four Bedroom Estate': 'Dinh thự Signature Bốn Phòng ngủ',
  'Water Courtyard Villa': 'Biệt thự Sân trong Mặt nước',
  'Forest Pavilion': 'Pavilion Rừng Thông',
};

const VI_ROOM_TYPES: Record<string, string> = {
  'Pool Villa': 'Biệt thự hồ bơi',
  'Family Villa': 'Biệt thự gia đình',
  Residence: 'Dinh thự',
  Signature: 'Dinh thự Signature',
  Pavilion: 'Biệt thự Pavilion',
  'Private Villa': 'Biệt thự riêng',
};

const VI_AMENITIES: Record<string, string> = {
  // Seeded by DataInitializer
  'Private pool': 'Hồ bơi riêng',
  'Infinity pool': 'Hồ bơi vô cực',
  Breakfast: 'Bữa sáng',
  'Wi-Fi': 'Wi-Fi',
  Garden: 'Sân vườn',
  Terrace: 'Sân hiên',
  Concierge: 'Dịch vụ concierge',
  'Airport transfer': 'Đưa đón sân bay',
  Spa: 'Spa',
  Kitchen: 'Bếp riêng',
  // Used by the offline fallback villas and the home page amenity list
  'Breakfast service': 'Phục vụ bữa sáng',
  'Garden terrace': 'Sân hiên vườn',
  'Open-air living': 'Không gian sống mở',
  'High-speed Wi-Fi': 'Wi-Fi tốc độ cao',
  Housekeeping: 'Dọn phòng hằng ngày',
  'Concierge planning': 'Concierge lên lịch trình',
  // Common names an admin is likely to add
  'Air conditioning': 'Điều hòa',
  Parking: 'Chỗ đỗ xe',
  Fireplace: 'Lò sưởi',
  Bathtub: 'Bồn tắm',
  BBQ: 'Khu BBQ',
  Gym: 'Phòng tập',
  'Room service': 'Phục vụ tại phòng',
};

const VI_DESCRIPTIONS: Record<string, string> = {
  // DataInitializer (live data)
  'A one-bedroom garden villa with a private heated pool, shaded stone terrace, and open-air living room overlooking pine valleys.':
    'Biệt thự một phòng ngủ giữa vườn, có hồ bơi nước ấm riêng, sân hiên lát đá rợp bóng mát và phòng khách mở nhìn ra thung lũng thông.',
  'Two quiet bedrooms, generous timber-and-linen living space, and a private courtyard terrace prepared for slow family mornings.':
    'Hai phòng ngủ yên tĩnh, không gian sinh hoạt rộng rãi bằng gỗ và vải lanh, cùng sân hiên trong riêng cho những buổi sáng thong thả của gia đình.',
  'A larger private hillside residence designed for hosted chef dinners, longer retreats, and unforgettable sunset infinity-pool rituals.':
    'Dinh thự riêng rộng hơn trên sườn đồi, dành cho bữa tối có đầu bếp riêng, những kỳ nghỉ dài ngày và khoảnh khắc hoàng hôn khó quên bên hồ bơi vô cực.',
  'The largest estate in our collection, offering panoramic lake and pine forest views, four master suites, private spa pavilion, and 24/7 butler service.':
    'Khu dinh thự lớn nhất trong bộ sưu tập, với tầm nhìn toàn cảnh hồ và rừng thông, bốn phòng ngủ chính, pavilion spa riêng và quản gia phục vụ 24/7.',
  'A tranquil courtyard villa arranged around reflective water features, natural stone, organic linen, and sunlit spaces for late breakfast rituals.':
    'Biệt thự sân trong tĩnh lặng, bố trí quanh mặt nước phản chiếu, đá tự nhiên, vải lanh hữu cơ và những góc nắng cho bữa sáng muộn.',
  'An intimate architectural pavilion crafted for couples seeking deep pine shade, the natural sound of mountain streams, and complete seclusion.':
    'Pavilion kiến trúc ấm cúng dành cho các cặp đôi tìm bóng thông sâu, tiếng suối núi tự nhiên và sự riêng tư trọn vẹn.',
  // villaFallbacks.ts (shown when the API is unreachable)
  'A one-bedroom garden villa with a private pool, shaded terrace, and open-air living room.':
    'Biệt thự một phòng ngủ giữa vườn, có hồ bơi riêng, sân hiên rợp bóng mát và phòng khách mở.',
  'Two quiet bedrooms, generous living space, and a terrace prepared for slow family days.':
    'Hai phòng ngủ yên tĩnh, không gian sinh hoạt rộng rãi và sân hiên cho những ngày thong thả của gia đình.',
  'A larger private residence for hosted dinners, longer retreats, and sunset pool rituals.':
    'Dinh thự riêng rộng hơn cho bữa tối tiếp khách, kỳ nghỉ dài ngày và khoảnh khắc hoàng hôn bên hồ bơi.',
  'The largest estate in our collection, offering panoramic views, four bedrooms, and complete privacy.':
    'Khu dinh thự lớn nhất trong bộ sưu tập, với tầm nhìn toàn cảnh, bốn phòng ngủ và sự riêng tư trọn vẹn.',
  'A courtyard villa arranged around water, linen, warm stone, and late breakfast rituals.':
    'Biệt thự sân trong bố trí quanh mặt nước, vải lanh, đá ấm và những bữa sáng muộn.',
  'A quiet pavilion for couples who want deep shade, forest sound, and a smaller footprint.':
    'Pavilion yên tĩnh cho các cặp đôi muốn bóng mát sâu, tiếng rừng và một không gian nhỏ gọn hơn.',
};

const VI: Record<'names' | 'roomTypes' | 'amenities' | 'descriptions', Record<string, string>> = {
  names: VI_VILLA_NAMES,
  roomTypes: VI_ROOM_TYPES,
  amenities: VI_AMENITIES,
  descriptions: VI_DESCRIPTIONS,
};

function localize(table: keyof typeof VI, source: string | null | undefined, lang: Lang): string {
  const text = source ?? '';
  if (lang !== 'vi' || !text) return text;
  const entries = VI[table];
  const key = text.trim();
  return Object.prototype.hasOwnProperty.call(entries, key) ? entries[key] : text;
}

export const villaNameLabel = (name: string | null | undefined, lang: Lang) => localize('names', name, lang);
export const roomTypeLabel = (roomType: string | null | undefined, lang: Lang) => localize('roomTypes', roomType, lang);
export const amenityLabel = (amenity: string | null | undefined, lang: Lang) => localize('amenities', amenity, lang);
export const villaDescriptionLabel = (description: string | null | undefined, lang: Lang) =>
  localize('descriptions', description, lang);
