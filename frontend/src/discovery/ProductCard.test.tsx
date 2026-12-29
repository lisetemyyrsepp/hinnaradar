import { fireEvent, render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { MemoryRouter } from 'react-router';
import type { ProductSummary } from '../api/types';
import { ProductCard } from './ProductCard';

const sample: ProductSummary = {
  id: 1,
  name: 'Näidistoode',
  brand: { id: 2, name: 'Näidisbränd' },
  category: { id: 3, name: 'Näidiskategooria', slug: 'naidiskategooria' },
  quantity: 0.4,
  quantityUnit: 'KG',
  packCount: 2,
  variableWeight: false,
  imageUrl: null,
};

function card(product: ProductSummary = sample) {
  return <MemoryRouter><ul><ProductCard product={product} /></ul></MemoryRouter>;
}

describe('product cards', () => {
  it('renders a named article with the exact canonical metadata', () => {
    render(card());
    const article = screen.getByRole('article', { name: 'Näidistoode' });
    expect(within(article).getByRole('heading', { name: 'Näidistoode', level: 3 })).toBeVisible();
    expect(within(article).getByRole('link', { name: 'Näidistoode' })).toHaveAttribute('href', '/products/1');
    expect(within(article).getByText('Näidisbränd')).toBeVisible();
    expect(within(article).getByText('Näidiskategooria')).toBeVisible();
    expect(within(article).getByText('Kogus: 400 g')).toBeVisible();
    expect(within(article).getByText('Pakke: 2')).toBeVisible();
    expect(within(article).queryByText('Kogus: 800 g')).not.toBeInTheDocument();
    expect(within(article).queryByText('Kogus: 200 g')).not.toBeInTheDocument();
  });

  it('does not invent brand, category, pack count or quantity information', () => {
    render(card({
      ...sample, brand: null, category: null, quantity: null, quantityUnit: null, packCount: 1,
    }));
    expect(screen.getByText('Kogus teadmata')).toBeVisible();
    expect(screen.queryByText('Näidisbränd')).not.toBeInTheDocument();
    expect(screen.queryByText('Näidiskategooria')).not.toBeInTheDocument();
    expect(screen.queryByText(/Pakke:/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Muutuv kaal/)).not.toBeInTheDocument();
  });

  it('shows variable-weight information without claiming a price or availability', () => {
    render(card({ ...sample, variableWeight: true }));
    expect(screen.getByText('Muutuv kaal')).toBeVisible();
    expect(screen.getByText('Kogus: 400 g')).toBeVisible();
    expect(screen.queryByText(/€|laos|hind:/i)).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: sample.name })).toHaveAttribute('href', '/products/1');
    expect(screen.queryByRole('button')).not.toBeInTheDocument();
  });

  it('uses only the supplied acceptable image URL with lazy loading and no referrer', () => {
    const url = 'https://cdn.example.test/product.jpg';
    const { container } = render(card({ ...sample, imageUrl: url }));
    const img = container.querySelector('img');
    expect(img).not.toBeNull();
    expect(img).toHaveAttribute('src', url);
    // The adjacent heading already names the product; the image is supplemental.
    expect(img).toHaveAttribute('alt', '');
    expect(img).toHaveAttribute('loading', 'lazy');
    expect(img).toHaveAttribute('decoding', 'async');
    expect(img).toHaveAttribute('referrerpolicy', 'no-referrer');
    expect(screen.queryByText('Pilt puudub')).not.toBeInTheDocument();
  });

  it('renders a fallback if no image URL exists', () => {
    const { container } = render(card());
    expect(screen.getByText('Pilt puudub')).toBeVisible();
    expect(container.querySelector('img')).toBeNull();
  });

  it('does not create an image element for a rejected URL', () => {
    const { container } = render(card({ ...sample, imageUrl: 'http://example.test/product.jpg' }));
    expect(screen.getByText('Pilt puudub')).toBeVisible();
    expect(container.querySelector('img')).toBeNull();
  });

  it('replaces a broken image with the fallback without retrying it', () => {
    const url = 'https://cdn.example.test/broken.jpg';
    const { container, rerender } = render(card({ ...sample, imageUrl: url }));
    const img = container.querySelector('img');
    expect(img).not.toBeNull();
    if (img) fireEvent.error(img);
    expect(screen.getByText('Pilt puudub')).toBeVisible();
    expect(container.querySelector('img')).toBeNull();
    rerender(card({ ...sample, name: 'Uus nimi', imageUrl: url }));
    expect(container.querySelector('img')).toBeNull();
    expect(screen.getByRole('heading', { name: 'Uus nimi' })).toBeVisible();
  });

  it('allows a new image URL to load after a previous URL failed', () => {
    const { container, rerender } = render(card({ ...sample, imageUrl: 'https://cdn.example.test/broken.jpg' }));
    const img = container.querySelector('img');
    expect(img).not.toBeNull();
    if (img) fireEvent.error(img);
    expect(screen.getByText('Pilt puudub')).toBeVisible();
    rerender(card({ ...sample, imageUrl: 'https://cdn.example.test/replacement.jpg' }));
    expect(container.querySelector('img')).toHaveAttribute('src', 'https://cdn.example.test/replacement.jpg');
    expect(screen.queryByText('Pilt puudub')).not.toBeInTheDocument();
  });
});
