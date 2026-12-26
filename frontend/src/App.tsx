import { Link, NavLink, Route, Routes } from 'react-router';

import { DiscoveryPage } from './discovery/DiscoveryPage';

function NotFoundPage() {
  return (
    <section aria-labelledby="not-found-title">
      <h1 id="not-found-title">Lehte ei leitud</h1>
      <p>Kontrolli aadressi või naase toodete lehele.</p>
      <Link to="/">Tagasi toodete juurde</Link>
    </section>
  );
}

export function App() {
  return (
    <>
      <a className="skip-link" href="#main-content">Liigu sisu juurde</a>
      <header className="site-header">
        <div className="container header-inner">
          <Link to="/" className="wordmark" aria-label="HinnaRadar">Hinna<span>Radar</span></Link>
          <nav aria-label="Peamenüü">
            <NavLink to="/" end>Tooted</NavLink>
          </nav>
        </div>
      </header>
      <main className="container main-content" id="main-content" tabIndex={-1}>
        <Routes>
          <Route path="/" element={<DiscoveryPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </main>
    </>
  );
}
