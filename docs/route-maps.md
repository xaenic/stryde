# Route maps in Stryde

Stryde uses osmdroid to render OpenStreetMap raster tiles. Public maps require no account or API key. The app requests tiles for the current viewport, identifies itself as Stryde, displays OpenStreetMap attribution, and caches viewed tiles on the device. The cache honours server expiry and uses HTTP validators when available. Session details show the recorded route on the Canvas preview when map tiles are unavailable.

## Download a trail area

1. Set up a self-hosted OpenStreetMap raster server that serves 256 × 256 XYZ tiles over HTTPS. A hosted provider works if its terms explicitly permit storing tiles for offline use.
2. Open **Stats → Favourite trails → Offline maps**. Enter the server's template, such as `https://maps.example.org/{z}/{x}/{y}.png`. Stryde uses this server for map views while the template is active.
3. Choose **Download area for offline** on a saved trail. Stryde downloads the trail bounding box for zoom levels 0–16, up to 256 tiles per area. It retains completed tiles if a download is cancelled or interrupted.
4. Keep the same template active to view the downloaded tiles. Use **Clear downloaded areas** to reclaim storage. Stryde allocates a maximum of 96 MiB to downloaded areas.

The OpenStreetMap Foundation's public tile endpoint is for interactive viewing. It prohibits area downloads, including small areas. The app only enables downloads for a configured alternate server and does not follow tile-server redirects. See the [OpenStreetMap tile usage policy](https://operations.osmfoundation.org/policies/tiles/).

Saved trails contain a local copy of the route. Deleting the source activity leaves that copy intact. Trail data and downloaded tiles are local to this installation.
