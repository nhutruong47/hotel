import { NotFoundPage } from '../features/content/NotFoundPage';

// Unknown routes and notFound() (e.g. a booking that is not the guest's) use the site's VI/EN 404.
export default function NotFound() {
  return <NotFoundPage />;
}
