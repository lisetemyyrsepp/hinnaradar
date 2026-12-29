import { useEffect, useRef } from 'react';
import { Link, NavLink, Route, Routes, useLocation, useMatch } from 'react-router';

import { DiscoveryPage, useDiscoveryModel } from './discovery/DiscoveryPage';
import { ProductDetailsPage } from './details/ProductDetailsPage';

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
  const discovery = useDiscoveryModel(useMatch('/') !== null);
  const { pathname } = useLocation();
  const previousPath = useRef(pathname);
  const main = useRef<HTMLElement>(null);

  useEffect(() => {
    if (previousPath.current !== pathname) {
      previousPath.current = pathname;
      main.current?.focus();
    }
  }, [pathname]);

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
      <main ref={main} className="container main-content" id="main-content" tabIndex={-1}>
        <Routes>
          <Route path="/" element={<DiscoveryPage model={discovery} />} />
          <Route path="/products/:id" element={<ProductDetailsPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </main>
    </>
  );
}
