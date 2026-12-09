'use client';

import React, { useEffect, useState } from 'react';
import { MapContainer, TileLayer, Marker, Popup } from 'react-leaflet';
import 'leaflet/dist/leaflet.css';
import L from 'leaflet';
import { useTranslation } from '../../../shared/i18n/hooks';

// Fix Leaflet's default icon path issues in Next.js
const icon = L.icon({
  iconUrl: 'https://unpkg.com/leaflet@1.7.1/dist/images/marker-icon.png',
  iconRetinaUrl: 'https://unpkg.com/leaflet@1.7.1/dist/images/marker-icon-2x.png',
  shadowUrl: 'https://unpkg.com/leaflet@1.7.1/dist/images/marker-shadow.png',
  iconSize: [25, 41],
  iconAnchor: [12, 41],
  popupAnchor: [1, -34],
  shadowSize: [41, 41]
});

type InteractiveMapProps = {
  latitude?: number;
  longitude?: number;
  name?: string;
};

export default function InteractiveMap({ latitude, longitude, name }: InteractiveMapProps) {
  const [isMounted, setIsMounted] = useState(false);
  const { t } = useTranslation();

  useEffect(() => {
    setIsMounted(true);
  }, []);

  if (!isMounted) {
    return <div className="h-[400px] w-full bg-slate-100 animate-pulse rounded-2xl flex items-center justify-center text-slate-400">{t('villas.mapLoading')}</div>;
  }

  // Default to Tuyen Lam Lake, Da Lat, Vietnam if not provided
  const lat = latitude || 11.9038;
  const lng = longitude || 108.4368;

  return (
    <div className="h-[400px] w-full rounded-2xl overflow-hidden shadow-lg border border-slate-200/60 z-0 relative">
      <MapContainer 
        center={[lat, lng]} 
        zoom={14} 
        scrollWheelZoom={false}
        className="h-full w-full"
      >
        <TileLayer
          attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
          url="https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png"
        />
        <Marker position={[lat, lng]} icon={icon}>
          <Popup>
            <div className="font-semibold">{name || t('villas.mapDefaultName')}</div>
            <div className="text-sm text-slate-500">{t('villas.mapTagline')}</div>
          </Popup>
        </Marker>
      </MapContainer>
    </div>
  );
}
