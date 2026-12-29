import { render as testingRender, screen, within } from '@testing-library/react';
import type { ReactElement } from 'react';
import { MemoryRouter } from 'react-router';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import type { Page, ProductSummary } from '../api/types';
import { ProductResults } from './ProductResults';

function render(element: ReactElement) {
  return testingRender(element, { wrapper: MemoryRouter });
}

function product(id: number): ProductSummary {
  return {
    id, name: 'Näidistoode ' + id, brand: null, category: null,
    quantity: null, quantityUnit: null, packCount: 1, variableWeight: false, imageUrl: null,
  };
}

function firstPage(): Page<ProductSummary> {
  return {
    items: Array.from({ length: 20 }, (_, index) => product(index + 1)),
    page: 0, size: 20, totalElements: 21, totalPages: 2, hasNext: true, hasPrevious: false,
  };
}

describe('product results presentation and keyboard focus', () => {
  it('renders each product as a card within the semantic product list', () => {
    render(<ProductResults state={{ status: 'success', page: firstPage() }} onPage={vi.fn()} onRetry={vi.fn()} />);
    const list = screen.getByRole('list', { name: 'Tooted' });
    expect(within(list).getAllByRole('listitem')).toHaveLength(20);
    expect(within(list).getAllByRole('article')).toHaveLength(20);
    expect(within(list).getByRole('article', { name: 'Näidistoode 1' })).toBeVisible();
  });

  it('keeps focus on the stable results landmark through pagination and loading', async () => {
    const user = userEvent.setup();
    const onPage = vi.fn();
    const onRetry = vi.fn();
    const { rerender } = render(
      <ProductResults state={{ status: 'success', page: firstPage() }} onPage={onPage} onRetry={onRetry} />,
    );
    const results = screen.getByRole('region', { name: 'Otsingutulemused' });
    await user.click(screen.getByRole('button', { name: 'Järgmine' }));
    expect(onPage).toHaveBeenCalledWith(1);
    expect(results).toHaveFocus();
    rerender(<ProductResults state={{ status: 'loading' }} onPage={onPage} onRetry={onRetry} />);
    expect(results).toHaveFocus();
    expect(results).toHaveAttribute('aria-busy', 'true');
    const page: Page<ProductSummary> = {
      items: [product(21)], page: 1, size: 20, totalElements: 21, totalPages: 2,
      hasNext: false, hasPrevious: true,
    };
    rerender(<ProductResults state={{ status: 'success', page }} onPage={onPage} onRetry={onRetry} />);
    expect(results).toHaveFocus();
    expect(results).toHaveAttribute('aria-busy', 'false');
    expect(screen.getByRole('article', { name: 'Näidistoode 21' })).toBeVisible();
  });

  it('preserves landmark focus when retrying a failed request', async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    const onPage = vi.fn();
    const { rerender } = render(
      <ProductResults state={{ status: 'error' }} onPage={onPage} onRetry={onRetry} />,
    );
    const results = screen.getByRole('region', { name: 'Otsingutulemused' });
    expect(screen.getByRole('alert')).toHaveTextContent('Toodete laadimine ebaõnnestus.');
    await user.click(screen.getByRole('button', { name: 'Proovi uuesti' }));
    expect(onRetry).toHaveBeenCalledOnce();
    expect(results).toHaveFocus();
    rerender(<ProductResults state={{ status: 'loading' }} onPage={onPage} onRetry={onRetry} />);
    expect(results).toHaveFocus();
  });

  it('disables pagination beyond the supported backend offset', () => {
    const onPage = vi.fn();
    const page: Page<ProductSummary> = {
      items: Array.from({ length: 20 }, (_, index) => product(index + 1)),
      page: 5000, size: 20, totalElements: 100040, totalPages: 5002,
      hasNext: true, hasPrevious: true,
    };
    render(<ProductResults state={{ status: 'success', page }} onPage={onPage} onRetry={vi.fn()} />);
    expect(screen.getByRole('button', { name: 'Järgmine' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Eelmine' })).toBeEnabled();
    expect(screen.getByText(/Päringupiirang on saavutatud/)).toBeVisible();
    expect(onPage).not.toHaveBeenCalled();
  });
});
