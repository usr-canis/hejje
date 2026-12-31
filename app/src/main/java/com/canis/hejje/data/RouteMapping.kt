package com.canis.hejje.data

import com.canis.hejje.data.db.RouteEntity
import com.canis.hejje.domain.BackupRoute
import com.canis.hejje.domain.RouteMark
import com.canis.hejje.domain.VehicleKind

/** Null for a kind of vehicle that only a newer Hejje knows: kept and passed on, not shown. */
fun RouteEntity.toMark(): RouteMark? = VehicleKind.entries.firstOrNull { it.name == kind }?.let { RouteMark(uuid, name, it, aLat, aLon, bLat, bLon, viaLat, viaLon, marked, hidden, createdAt, editedAt) }
fun RouteEntity.packed() = BackupRoute(uuid, name, kind, aLat, aLon, bLat, bLon, viaLat, viaLon, marked, hidden, createdAt, editedAt)
fun BackupRoute.entity(id: Long = 0) = RouteEntity(id, uuid, name, kind, aLat, aLon, bLat, bLon, viaLat, viaLon, marked, hidden, createdAt, editedAt)
fun RouteMark.entity(id: Long = 0) = RouteEntity(id, uuid, name, kind.name, aLat, aLon, bLat, bLon, viaLat, viaLon, marked, hidden, createdAt, editedAt)
