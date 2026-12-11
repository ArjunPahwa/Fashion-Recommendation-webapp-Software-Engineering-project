import { SHOPPING_FOR } from '../api.js';

/** A blank age is no age; anything else is sent as typed, for the backend to judge. */
export function ageOf(text) {
  const trimmed = String(text ?? '').trim();
  return trimmed === '' ? null : Number(trimmed);
}

/**
 * "What are you shopping for?" and age, shared by registration and the
 * preferences screen. The rules (shopping-for required, age 16 to 120) are
 * the backend's; the form shows its answer rather than restating them.
 */
export default function ShoppingFields({ shoppingFor, age, onShoppingFor, onAge }) {
  return (
    <>
      <label>
        What are you shopping for?
        <select value={shoppingFor ?? ''} onChange={(event) => onShoppingFor(event.target.value)}>
          <option value="">Choose one…</option>
          {SHOPPING_FOR.map((group) => <option key={group} value={group}>{group}</option>)}
        </select>
      </label>
      <label>
        Age (optional)
        <input
          type="number"
          inputMode="numeric"
          value={age ?? ''}
          onChange={(event) => onAge(event.target.value)}
        />
      </label>
    </>
  );
}
