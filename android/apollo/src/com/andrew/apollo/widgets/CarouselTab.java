/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.andrew.apollo.widgets;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.andrew.apollo.cache.ImageFetcher;
import com.andrew.apollo.utils.ApolloUtils;
import com.andrew.apollo.utils.BitmapUtils;
import com.andrew.apollo.utils.MusicUtils;
import com.andrew.apollo.utils.SongArtwork;
import com.frostwire.android.R;
import com.frostwire.android.util.FWImageLoader;
import com.frostwire.android.util.SystemUtils;
import java.util.function.Supplier;

/**
 * One tab of the {@link ProfileTabCarousel}: a photo or album art with a label and a colored strip
 * that shows when the tab is selected, kept under a dimming, touch-intercepting overlay.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public class CarouselTab extends FrameLayoutWithOverlay {

  private ImageView mPhoto;

  private ImageView mAlbumArt;

  private TextView mLabelView;

  private View mAlphaLayer;

  private View mColorstrip;

  private final ImageFetcher mFetcher;

  /**
   * Creates the tab as inflated from XML.
   *
   * @param context the {@code Activity} the view runs in, used to get the image fetcher; it must be
   *     an Activity or the constructor throws a ClassCastException
   * @param attrs the attributes from the layout XML
   */
  public CarouselTab(final Context context, final AttributeSet attrs) {
    super(context, attrs);
    mFetcher = ApolloUtils.getImageFetcher((Activity) context);
  }

  /** {@inheritDoc} */
  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();
    mPhoto = findViewById(R.id.profile_tab_photo);
    mAlbumArt = findViewById(R.id.profile_tab_album_art);
    mLabelView = findViewById(R.id.profile_tab_label);
    mAlphaLayer = findViewById(R.id.profile_tab_alpha_overlay);
    mColorstrip = findViewById(R.id.profile_tab_colorstrip);
    // Set the alpha layer
    setAlphaLayer(mAlphaLayer);
  }

  /** {@inheritDoc} */
  @Override
  public void setSelected(final boolean selected) {
    super.setSelected(selected);
    if (selected) {
      mColorstrip.setVisibility(View.VISIBLE);
    } else {
      mColorstrip.setVisibility(View.GONE);
    }
  }

  /**
   * Used to set the artist image in the artist profile.
   *
   * @param context The {@link Context} to use.
   * @param artist The name of the artist in the profile the user is viewing.
   */
  public void setArtistPhoto(final Activity context, final String artist) {
    if (!TextUtils.isEmpty(artist)) {
      mFetcher.loadArtistImage(artist, mPhoto);
    } else {
      setDefault(context);
    }
  }

  /** Filter used to blur image in FWImageLoader */
  private static class BlurFilter implements FWImageLoader.Filter {
    @Override
    public Bitmap filter(Bitmap source) {
      // scale down image to operate in less pixels
      final int origW = source.getWidth();
      final int origH = source.getHeight();
      final int scaledW = (int) (origW * 0.5f);
      final int scaledH = (int) (origH * 0.5f);
      Bitmap scaledBitmap = Bitmap.createScaledBitmap(source, scaledW, scaledH, true);
      source.recycle();
      Bitmap blurredBitmap = BitmapUtils.stackBlur(scaledBitmap, 16);
      scaledBitmap.recycle();
      return blurredBitmap;
    }

    @Override
    public String params() {
      return "default_blur";
    }
  }

  /**
   * Used to blur the artist image in the album profile.
   *
   * @param context The {@link Context} to use.
   * @param artist The artist nmae used to fetch the cached artist image.
   * @param album The album name used to fetch the album art in case the artist image is missing.
   */
  public void blurPhoto(final Activity context, final String artist, final String album) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> blurPhoto(context, artist, album));
      return;
    }
    final long albumId = MusicUtils.getIdForAlbum(context, album, artist);
    FWImageLoader.Filter filter = new BlurFilter();
    SystemUtils.postToUIThread(
        () -> {
          final FWImageLoader loader = FWImageLoader.getInstance(context.getApplicationContext());
          loader.load(
              FWImageLoader.getArtistArtUri(artist),
              FWImageLoader.getAlbumArtUri(albumId),
              filter,
              mPhoto,
              true,
              R.drawable.default_artwork);
        });
  }

  /**
   * Used to set the album art in the album profile.
   *
   * @param context The {@link Context} to use.
   * @param album The name of the album in the profile the user is viewing.
   */
  public void setAlbumPhoto(final Activity context, final String album, final String artist) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> setAlbumPhoto(context, album, artist));
      return;
    }
    if (!TextUtils.isEmpty(album)) {
      final long albumId = MusicUtils.getIdForAlbum(context, album, artist);
      SystemUtils.postToUIThread(
          () -> {
            mAlbumArt.setVisibility(View.VISIBLE);
            mFetcher.loadAlbumImage(artist, album, albumId, mAlbumArt);
          });
    } else {
      SystemUtils.postToUIThread(() -> setDefault(context));
    }
  }

  /**
   * Used to set the album art in the artist profile.
   *
   * @param context The {@link Context} to use.
   * @param artist The name of the artist in the profile the user is viewing.
   */
  public void setArtistAlbumPhoto(final Activity context, final String artist) {
    if (SystemUtils.isUIThread()) {
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.MISC, () -> setArtistAlbumPhoto(context, artist));
      return;
    }
    final String lastAlbum = MusicUtils.getLastAlbumForArtist(context, artist);
    if (!TextUtils.isEmpty(lastAlbum)) {
      final long albumId = MusicUtils.getIdForAlbum(context, lastAlbum, artist);
      SystemUtils.postToUIThread(
          () -> {
            // Set the last album the artist played
            mFetcher.loadAlbumImage(artist, lastAlbum, albumId, mPhoto);
            // Play the album
            mPhoto.setOnClickListener(
                v -> {
                  boolean shuffleEnabled = MusicUtils.isShuffleEnabled();
                  SystemUtils.postToHandler(
                      SystemUtils.HandlerThreadName.MISC,
                      () -> {
                        final long[] albumList =
                            MusicUtils.getSongListForAlbum(v.getContext(), albumId);
                        MusicUtils.playFDs(albumList, 0, shuffleEnabled);
                      });
                });
          });
    } else {
      SystemUtils.postToUIThread(() -> setDefault(context));
    }
  }

  /**
   * Sets the header image of a playlist, genre, Favorites or Last added: the album art of the first
   * of its {@code songs} on an album, or the default. It looked the image up by name in a cache
   * nothing ever wrote, so the default always showed (frostwire/frostwire#1461).
   *
   * @param songs the list's songs; read on a background thread
   */
  public void setSongsPhoto(final Activity context, final Supplier<long[]> songs) {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          final long albumId =
              SongArtwork.firstAlbumId(
                  songs.get(), songId -> MusicUtils.getAlbumIdForSong(context, songId));
          SystemUtils.postToUIThread(
              () -> {
                if (albumId < 0) {
                  setDefault(context);
                  return;
                }
                FWImageLoader.getInstance(context)
                    .load(FWImageLoader.getAlbumArtUri(albumId), mPhoto, R.drawable.header_temp);
              });
        });
  }

  /**
   * Shows the default header image ({@code header_temp}) as the tab's photo.
   *
   * @param context used to load the drawable
   */
  public void setDefault(final Context context) {
    mPhoto.setImageDrawable(ContextCompat.getDrawable(context, R.drawable.header_temp));
  }

  /**
   * Sets the text of the tab's label.
   *
   * @param label the new label
   */
  public void setLabel(final String label) {
    mLabelView.setText(label);
  }

  /** Selects the label view. */
  public void showSelectedState() {
    mLabelView.setSelected(true);
  }

  /** Deselects the label view. */
  public void showDeselectedState() {
    mLabelView.setSelected(false);
  }
}
