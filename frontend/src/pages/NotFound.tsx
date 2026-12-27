import { Link } from 'react-router'
import { PageHeading } from '../components/PageHeading'

export function NotFound() {
  return (
    <div className="panel message">
      <PageHeading title="Page not found">There is no such page</PageHeading>
      <Link to="/">See the current picks</Link>
    </div>
  )
}
