import type { Lang } from '../../shared/settings/SettingsContext';

export type FaqItem = { q: string; a: string };
export type FaqCategory = { id: string; category: string; items: FaqItem[] };

/**
 * Guest-facing FAQ for the account Support page. Facts must match the running system:
 * - refunds: BookingService.calculateRefund (>= 3 days before check-in 100%, 1–2 days 50%, check-in day or later 0%)
 * - unpaid holds: app.booking.hold-minutes (15 by default); the exact deadline is shown at payment
 * - check-in 14:00 / check-out 11:00: villas.checkInRule / villas.checkOutRule
 */
export const SUPPORT_FAQS: Record<Lang, FaqCategory[]> = {
  vi: [
    {
      id: 'booking',
      category: 'Đặt phòng',
      items: [
        {
          q: 'Làm thế nào để đặt phòng?',
          a: 'Chọn villa và ngày lưu trú, nhấn "Đặt phòng" rồi hoàn tất thanh toán. Đặt phòng được xác nhận ngay khi chúng tôi nhận được thanh toán và bạn sẽ nhận email xác nhận.',
        },
        {
          q: 'Đặt phòng chưa thanh toán được giữ bao lâu?',
          a: 'Ngày bạn chọn được giữ trong thời gian ngắn (thường là 15 phút) để bạn thanh toán; hạn chót hiển thị ngay trên trang thanh toán. Sau thời hạn này, đặt phòng hết hạn và ngày được mở lại cho khách khác.',
        },
        {
          q: 'Tôi có thể đổi ngày lưu trú không?',
          a: 'Việc đổi ngày phụ thuộc vào tình trạng phòng trống. Vui lòng liên hệ qua biểu mẫu hỗ trợ hoặc điện thoại, đội ngũ của chúng tôi sẽ hỗ trợ bạn ngay.',
        },
      ],
    },
    {
      id: 'cancellation',
      category: 'Hủy phòng & hoàn tiền',
      items: [
        {
          q: 'Chính sách hủy phòng như thế nào?',
          a: 'Hủy từ 3 ngày trở lên trước ngày nhận phòng: hoàn 100%. Hủy trước 1–2 ngày: hoàn 50%. Hủy vào ngày nhận phòng hoặc sau đó: không hoàn tiền. Số tiền hoàn được hiển thị trong đặt phòng sau khi hủy.',
        },
        {
          q: 'Bao lâu thì tôi nhận được tiền hoàn?',
          a: 'Khoản hoàn đã duyệt được xử lý trong 5–7 ngày làm việc và trả về phương thức thanh toán ban đầu. Thời gian xử lý của ngân hàng có thể khác nhau.',
        },
        {
          q: 'Nếu khách sạn hủy đặt phòng của tôi thì sao?',
          a: 'Trong trường hợp hiếm hoi chúng tôi phải hủy đặt phòng, bạn sẽ được hoàn tiền toàn bộ và đội ngũ của chúng tôi sẽ cùng bạn tìm phương án thay thế hoặc bồi hoàn phù hợp.',
        },
      ],
    },
    {
      id: 'stay',
      category: 'Trong kỳ nghỉ',
      items: [
        {
          q: 'Giờ nhận phòng và trả phòng là khi nào?',
          a: 'Nhận phòng từ 14:00 và trả phòng trước 11:00. Nhận phòng sớm hoặc trả phòng muộn tùy thuộc tình trạng phòng — vui lòng liên hệ trước với chúng tôi.',
        },
        {
          q: 'Có dịch vụ đưa đón sân bay không?',
          a: 'Có, chúng tôi cung cấp dịch vụ đưa đón sân bay riêng. Vui lòng liên hệ đội ngũ concierge khi đặt phòng để sắp xếp.',
        },
      ],
    },
  ],
  en: [
    {
      id: 'booking',
      category: 'Booking',
      items: [
        {
          q: 'How do I make a reservation?',
          a: 'Choose a villa and your dates, click "Book Now" and complete payment. Your booking is confirmed as soon as we receive payment, and a confirmation email is sent to you.',
        },
        {
          q: 'How long is an unpaid booking held?',
          a: 'Your dates are held for a short time (usually 15 minutes) while you pay; the exact deadline is shown on the payment page. After that the booking expires and the dates are released to other guests.',
        },
        {
          q: 'Can I modify my booking dates?',
          a: 'Date changes are subject to availability. Please contact us through the Support form or by phone and our team will assist you promptly.',
        },
      ],
    },
    {
      id: 'cancellation',
      category: 'Cancellation & Refunds',
      items: [
        {
          q: 'What is the cancellation policy?',
          a: 'Cancel 3 or more days before check-in: 100% refund. Cancel 1–2 days before: 50% refund. Cancel on or after the check-in date: no refund. The refund amount is shown on the booking once it is cancelled.',
        },
        {
          q: 'How long does a refund take?',
          a: 'Approved refunds are processed within 5–7 business days and returned to your original payment method. Bank processing times may vary.',
        },
        {
          q: 'What happens if the property cancels my booking?',
          a: 'In the rare event we must cancel your booking, you will receive a full refund and our team will work with you to find an alternative or offer compensation.',
        },
      ],
    },
    {
      id: 'stay',
      category: 'During Your Stay',
      items: [
        {
          q: 'What time is check-in and check-out?',
          a: 'Check-in is from 14:00 and check-out is by 11:00. Early check-in and late check-out depend on availability — please contact us in advance.',
        },
        {
          q: 'Is airport transfer available?',
          a: 'Yes, we offer private airport transfers. Please contact our concierge team when you book to arrange pick-up.',
        },
      ],
    },
  ],
};

/** Case-insensitive search over questions and answers; categories without matches are dropped. */
export function filterFaqs(categories: FaqCategory[], query: string): FaqCategory[] {
  const needle = query.trim().toLocaleLowerCase();
  if (!needle) return categories;
  return categories
    .map((cat) => ({
      ...cat,
      items: cat.items.filter((item) =>
        item.q.toLocaleLowerCase().includes(needle) || item.a.toLocaleLowerCase().includes(needle)),
    }))
    .filter((cat) => cat.items.length > 0);
}
