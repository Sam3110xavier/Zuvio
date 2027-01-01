# OneTube enhancement blueprint

Start from ass-one-tube at 46bec37. Keep the existing Home shortcut, account service, native player, stream recovery and Watch Party transport. Scope UI and browsing state to the Android OneTube package.

## 1. Discovery and data

- Keep the provider's signed-in Home ranking. Use returned shelf titles for topic chips. Avoid repeated videos within a page and across continuations of a shelf. Preserve videos shared by distinct topics.
- Store search filters, active channel and paging state in the page history. Restore the original filters on Back. Discard late responses when navigation changes.
- Send type, recency, length and order to the search service. Use channel-specific search and provider sort tokens. Read channel art and subscription status only from matching channels. Never invent counts, banners or recommendations.

## 2. Browsing

- Use responsive video grids and a horizontal Shorts shelf. Support creator navigation, Watch Later and local progress removal from cards.
- Give channels an identity header, follow controls, content sections, sorting and search. Use the supplied channel image or an initial when metadata is missing.
- Add a subscribed-creator strip and shortcuts to Watch Later and Liked videos. Preserve the existing account playlists and history. Clearing local progress does not delete remote YouTube history.

## 3. Playback

- Use a single preview player for vertical Shorts. Stop previews off-screen, during full playback and while the miniplayer is active. Keep full playback in the native player.
- Use existing metadata for description, chapter navigation and related videos. Keep existing comments, replies, queue and miniplayer infrastructure. Guests follow the host.

## Device review after integration

Check signed-out and signed-in feeds, account switching, empty and private channels, duplicate and slow page responses, Back during search, phone and tablet layouts, Shorts scrolling, miniplayer handoff, host and guest behaviour and long playback after link refresh.
