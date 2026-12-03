#pragma once

#include "geometry.hpp"
#include <manifold/manifold.h>
#include <mutex>
#include <utility>

namespace phyworks {
struct MeshData {
    std::vector<float> vertices;
    std::vector<int32_t> triangles;
    double volume = 0;
};

class Solid {
public:
    Solid(std::vector<float> vertices, std::vector<int32_t> indices);
    explicit Solid(manifold::Manifold shape);
    double subtract_tunnel(Vec3 entry, Vec3 exit, double radius_entry, double radius_exit, int segments);
    double raise_rim(Vec3 center, Vec3 outward, double radius, double height, double volume_budget, int segments);
    std::pair<manifold::Manifold, manifold::Manifold> split_by_plane(Vec3 normal, double offset) const;
    MeshData export_mesh() const;
    double volume() const;
    manifold::Manifold copy() const;

private:
    mutable std::mutex mutex_;
    manifold::Manifold shape_;
};
}
