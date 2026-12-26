import { ApiError } from './errors';
import type {
  BrandSummary, CategoryOption, CategorySummary, Page, ProductDetails,
  ProductSummary, QuantityUnit,
} from './types';

type JsonObject = Record<string, unknown>;

function invalid(field: string): never {
  throw new ApiError('invalid-response', 'Invalid catalogue response: ' + field);
}

function object(value: unknown): JsonObject {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    return invalid('object');
  }
  return value as JsonObject;
}

function text(value: unknown, field: string): string {
  return typeof value === 'string' ? value : invalid(field);
}

function nullableText(value: unknown, field: string): string | null {
  return value === null ? null : text(value, field);
}

function integer(value: unknown, field: string, min: number): number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= min
    ? value : invalid(field);
}

function bool(value: unknown, field: string): boolean {
  return typeof value === 'boolean' ? value : invalid(field);
}

function quantity(value: unknown): number | null {
  return value === null ||
    (typeof value === 'number' && Number.isFinite(value) && value > 0)
    ? value : invalid('quantity');
}

function unit(value: unknown): QuantityUnit | null {
  return value === null || value === 'KG' || value === 'L' || value === 'PCS'
    ? value : invalid('quantityUnit');
}

export function decodeBrand(value: unknown): BrandSummary {
  const x = object(value);
  return { id: integer(x.id, 'brand.id', 1), name: text(x.name, 'brand.name') };
}

function decodeCategory(value: unknown): CategorySummary {
  const x = object(value);
  return {
    id: integer(x.id, 'category.id', 1),
    name: text(x.name, 'category.name'),
    slug: text(x.slug, 'category.slug'),
  };
}

export function decodeCategoryOption(value: unknown): CategoryOption {
  const x = object(value);
  return {
    ...decodeCategory(x),
    parentId: x.parentId === null ? null : integer(x.parentId, 'parentId', 1),
  };
}

export function decodeProduct(value: unknown): ProductSummary {
  const x = object(value);
  const amount = quantity(x.quantity);
  const amountUnit = unit(x.quantityUnit);
  if ((amount === null) !== (amountUnit === null)) {
    return invalid('quantity and quantityUnit');
  }
  return {
    id: integer(x.id, 'product.id', 1),
    name: text(x.name, 'product.name'),
    brand: x.brand === null ? null : decodeBrand(x.brand),
    category: x.category === null ? null : decodeCategory(x.category),
    quantity: amount,
    quantityUnit: amountUnit,
    packCount: integer(x.packCount, 'packCount', 1),
    variableWeight: bool(x.variableWeight, 'variableWeight'),
    imageUrl: nullableText(x.imageUrl, 'imageUrl'),
  };
}

export function decodeProductDetails(value: unknown): ProductDetails {
  const x = object(value);
  return { ...decodeProduct(x), description: nullableText(x.description, 'description') };
}

export function decodePage<T>(
  value: unknown,
  decodeItem: (value: unknown) => T,
  expectedPage: number,
  expectedSize: number,
): Page<T> {
  const x = object(value);
  const page = integer(x.page, 'page', 0);
  const size = integer(x.size, 'size', 1);
  const totalElements = integer(x.totalElements, 'totalElements', 0);
  const totalPages = integer(x.totalPages, 'totalPages', 0);
  const hasNext = bool(x.hasNext, 'hasNext');
  const hasPrevious = bool(x.hasPrevious, 'hasPrevious');

  if (page !== expectedPage || size !== expectedSize || size > 100) {
    return invalid('requested page or size');
  }
  if (totalPages !== Math.ceil(totalElements / size) ||
      hasNext !== (page + 1 < totalPages) || hasPrevious !== (page > 0)) {
    return invalid('pagination metadata');
  }
  if (!Array.isArray(x.items) || x.items.length > size) {
    return invalid('items');
  }
  // Beyond-end pages are valid, but cannot contain items.
  if (x.items.length !== Math.max(0, Math.min(size, totalElements - page * size))) {
    return invalid('item count');
  }
  return {
    items: x.items.map(decodeItem),
    page, size, totalElements, totalPages, hasNext, hasPrevious,
  };
}
