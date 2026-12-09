import { describe, expect, it, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import ProductImage from '../views/ProductImage.jsx';
import { fail } from './http.js';
import { signIn } from '../session.js';

function imageResponse() {
  return {
    ok: true,
    status: 200,
    blob: async () => new Blob(['bytes'], { type: 'image/jpeg' }),
  };
}

describe('ProductImage', () => {
  beforeEach(() => {
    signIn({ token: 'a-token', role: 'CUSTOMER' });
    // jsdom implements neither of these.
    vi.stubGlobal('URL', {
      ...URL,
      createObjectURL: vi.fn(() => 'blob:fake-url'),
      revokeObjectURL: vi.fn(),
    });
  });

  it('fetches the image with the bearer token, because an img tag cannot', async () => {
    // This is the whole reason the component exists. A plain <img src> sends
    // no Authorization header, and /api/** is authenticated, so every product
    // photograph would be a 401 rendered as a broken image.
    const fetch = vi.fn().mockResolvedValue(imageResponse());
    vi.stubGlobal('fetch', fetch);

    render(<ProductImage productId="0358753001" name="Tilda tank" />);

    await waitFor(() => expect(fetch).toHaveBeenCalled());
    expect(fetch).toHaveBeenCalledWith(
      '/api/products/0358753001/image',
      expect.objectContaining({
        headers: expect.objectContaining({ Authorization: 'Bearer a-token' }),
      }),
    );
  });

  it('renders the image from a blob url, described by the product name', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(imageResponse()));

    render(<ProductImage productId="0358753001" name="Tilda tank" />);

    const image = await screen.findByRole('img', { name: 'Tilda tank' });
    expect(image).toHaveAttribute('src', 'blob:fake-url');
  });

  it('draws a placeholder when the product has no photograph', async () => {
    // Part of the catalogue has no image. That is an ordinary outcome, not a
    // failure, so it must not render as a broken-image icon.
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(fail(404)));

    render(<ProductImage productId="9999999999" name="No picture" />);

    expect(await screen.findByTestId('image-placeholder')).toBeInTheDocument();
    expect(screen.queryByRole('img')).not.toBeInTheDocument();
  });

  it('releases the blob url when it goes away', async () => {
    // A grid of twenty cards re-rendered on every view switch would otherwise
    // hold every blob it ever created until the tab closes.
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(imageResponse()));

    const view = render(<ProductImage productId="0358753001" name="Tilda tank" />);
    await screen.findByRole('img', { name: 'Tilda tank' });
    view.unmount();

    await waitFor(() => expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:fake-url'));
  });
});
