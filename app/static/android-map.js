// В WebView передаются только координаты, подписи и номер выбранной метки.
function showHouses(houses, selected) {
    const target = document.querySelector("#map");
    // WebView может открыть страницу до первого измерения окна Compose.
    if (!target.clientWidth || !target.clientHeight) {
        requestAnimationFrame(() => showHouses(houses, selected));
        return;
    }
    const message = document.querySelector("#message");
    const source = new ol.source.OSM({ referrerPolicy: "strict-origin-when-cross-origin" });
    source.once("tileloaderror", () => {
        message.textContent = "Карта загружена не полностью. Доступны метки, список и ручной ввод.";
        message.hidden = false;
    });
    const view = new ol.View({ minZoom: 7, maxZoom: 19, enableRotation: false });
    const map = new ol.Map({
        target,
        view,
        layers: [new ol.layer.Tile({ source })],
        controls: [new ol.control.Zoom(), new ol.control.Attribution({ collapsible: false })],
    });
    const bounds = ol.extent.createEmpty();
    houses.forEach(([longitude, latitude, address], index) => {
        const position = ol.proj.fromLonLat([longitude, latitude]);
        const marker = document.createElement("button");
        marker.className = "house";
        marker.textContent = String(index + 1);
        marker.dataset.index = index;
        marker.setAttribute("aria-label", address);
        marker.setAttribute("aria-current", String(index === selected));
        map.addOverlay(new ol.Overlay({
            element: marker, position, positioning: "center-center", stopEvent: false,
        }));
        ol.extent.extendCoordinate(bounds, position);
    });
    view.fit(bounds, { padding: [36, 36, 36, 36], maxZoom: 18 });
    map.on("singleclick", event => {
        const index = event.originalEvent.target.dataset.index;
        const [lon, lat] = ol.proj.toLonLat(event.coordinate);
        // Приложение перехватывает выбор до перехода по ссылке.
        location.href = index === undefined
            ? `housing://point?lat=${lat}&lon=${lon}`
            : `housing://marker?index=${index}`;
    });
    message.hidden = true;
}
