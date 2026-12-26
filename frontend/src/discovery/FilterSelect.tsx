import type { FilterOptions } from './useFilterOptions';

interface FilterSelectProps {
  id: string;
  label: string;
  allLabel: string;
  moreLabel: string;
  retryLabel: string;
  value: string;
  onChange: (value: string) => void;
  options: FilterOptions;
}

export function FilterSelect({
  id, label, allLabel, moreLabel, retryLabel, value, onChange, options,
}: FilterSelectProps) {
  const messageId = id + '-message';
  const showMessage = options.status !== 'success' || options.hasMore || options.incomplete;
  return (
    <div className="filter-field">
      <label htmlFor={id}>{label}</label>
      <select
        id={id}
        value={value}
        disabled={options.items.length === 0}
        aria-describedby={showMessage ? messageId : undefined}
        onChange={event => onChange(event.target.value)}
      >
        <option value="">{allLabel}</option>
        {options.items.map(option => (
          <option key={option.id} value={option.id}>{option.name}</option>
        ))}
      </select>
      {showMessage && (
        <div className="filter-message" id={messageId}>
          {options.status === 'loading' && <span role="status">Laadimine…</span>}
          {options.status === 'error' && (
            <>
              <span role="alert">Valikute laadimine ebaõnnestus.</span>
              <button type="button" className="text-button" onClick={options.retry}>{retryLabel}</button>
            </>
          )}
          {options.incomplete && <span role="status">Valikud võisid laadimise ajal muutuda. Värskenda lehte.</span>}
          {options.status === 'success' && options.hasMore && (
            <>
              <span>{options.items.length} / {options.totalElements} valikut</span>
              {options.limited ? (
                <span>Rohkem valikuid pole selle päringupiirangu tõttu saadaval.</span>
              ) : (
                <button type="button" className="text-button" onClick={options.loadMore}>{moreLabel}</button>
              )}
            </>
          )}
        </div>
      )}
    </div>
  );
}
