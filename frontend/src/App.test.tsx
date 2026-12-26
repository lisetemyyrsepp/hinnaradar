import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { App } from './App';

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  fetchMock.mockReset();
  fetchMock.mockImplementation(async input => {
    const url = new URL(String(input), 'http://localhost');
    return new Response(JSON.stringify({
      items: [], page: Number(url.searchParams.get('page')), size: Number(url.searchParams.get('size')),
      totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false,
    }), { headers: { 'Content-Type': 'application/json' } });
  });
  vi.stubGlobal('fetch', fetchMock);
});

afterEach(() => { vi.unstubAllGlobals(); });

function renderAt(path: string) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>,
  );
}

describe('application foundation', () => {
  it('renders the product discovery landing page and navigation', async () => {
    renderAt('/');
    await screen.findByText('Tooteid ei leitud.');
    expect(screen.getByRole('heading', { name: 'Toodete otsing' })).toBeVisible();
    expect(screen.getByRole('link', { name: 'HinnaRadar' })).toHaveAttribute('href', '/');
    expect(screen.getByRole('link', { name: 'Tooted' })).toHaveAttribute('aria-current', 'page');
  });

  it('identifies the main landmark and keyboard skip destination', async () => {
    renderAt('/');
    await screen.findByText('Tooteid ei leitud.');
    expect(screen.getByRole('main')).toHaveAttribute('id', 'main-content');
    expect(screen.getByRole('link', { name: 'Liigu sisu juurde' }))
      .toHaveAttribute('href', '#main-content');
  });

  it('renders a distinct not-found page for unimplemented routes', () => {
    renderAt('/unknown');
    expect(screen.getByRole('heading', { name: 'Lehte ei leitud' })).toBeVisible();
    expect(screen.queryByRole('heading', { name: 'Toodete otsing' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Tooted' })).not.toHaveAttribute('aria-current');
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('can navigate back to the product discovery page', async () => {
    const user = userEvent.setup();
    renderAt('/unknown');
    await user.click(screen.getByRole('link', { name: 'Tagasi toodete juurde' }));
    expect(await screen.findByRole('heading', { name: 'Toodete otsing' })).toBeVisible();
    await screen.findByText('Tooteid ei leitud.');
    expect(screen.getByRole('link', { name: 'Tooted' })).toHaveAttribute('aria-current', 'page');
  });
});
