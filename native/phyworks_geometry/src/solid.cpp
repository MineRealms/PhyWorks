#include "solid.hpp"
#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace phyworks {
namespace {
constexpr size_t max_triangles = 250000;
constexpr size_t max_vertices = max_triangles * 3;

double dot(Vec3 a, Vec3 b) { return a.x * b.x + a.y * b.y + a.z * b.z; }
Vec3 add(Vec3 a, Vec3 b) { return {a.x + b.x, a.y + b.y, a.z + b.z}; }
Vec3 scale(Vec3 a, double value) { return {a.x * value, a.y * value, a.z * value}; }
Vec3 cross(Vec3 a, Vec3 b) { return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x}; }
Vec3 normalized(Vec3 a) {
    double length = std::sqrt(dot(a, a));
    if (!std::isfinite(length) || length < 1e-8) throw std::invalid_argument("Degenerate solid direction");
    return scale(a, 1.0 / length);
}

manifold::Manifold make_solid(const std::vector<float>& vertices, const std::vector<int32_t>& indices) {
    if (vertices.size() < 9 || vertices.size() % 3 || vertices.size() / 3 > max_vertices
            || indices.empty() || indices.size() % 3 || indices.size() / 3 > max_triangles)
        throw std::invalid_argument("Solid mesh exceeds the bounded CSG budget");
    manifold::MeshGL64 mesh;
    mesh.numProp = 3;
    mesh.vertProperties.reserve(vertices.size());
    for (float value : vertices) {
        if (!std::isfinite(value) || std::abs(value) > 8192) throw std::invalid_argument("Invalid solid coordinate");
        mesh.vertProperties.push_back(value);
    }
    mesh.triVerts.reserve(indices.size());
    for (int32_t index : indices) {
        if (index < 0 || static_cast<size_t>(index) >= vertices.size() / 3)
            throw std::invalid_argument("Solid index is outside the vertex array");
        mesh.triVerts.push_back(static_cast<uint32_t>(index));
    }
    mesh.tolerance = 1e-7;
    mesh.Merge();
    manifold::Manifold solid(mesh);
    if (solid.Status() != manifold::Manifold::Error::NoError || solid.IsEmpty() || solid.Volume() <= 1e-12)
        throw std::invalid_argument("Mesh must describe a closed, consistently oriented solid");
    return solid;
}

manifold::Manifold make_tunnel(Vec3 entry, Vec3 exit, double radius_entry, double radius_exit, int segments) {
    if (!std::isfinite(radius_entry) || !std::isfinite(radius_exit) || radius_entry <= 0 || radius_exit <= 0
            || radius_entry > 1 || radius_exit > 1 || segments < 8 || segments > 64)
        throw std::invalid_argument("Invalid tunnel dimensions or segment budget");
    Vec3 axis = normalized({exit.x - entry.x, exit.y - entry.y, exit.z - entry.z});
    double length = std::sqrt(dot({exit.x-entry.x, exit.y-entry.y, exit.z-entry.z},
                                  {exit.x-entry.x, exit.y-entry.y, exit.z-entry.z}));
    if (!std::isfinite(length) || length < 1e-5 || length > 64)
        throw std::invalid_argument("Invalid tunnel length");
    double pad = std::max(1e-7, length * 0.0001);
    double slope = (radius_exit - radius_entry) / length;
    double low_radius = std::clamp(radius_entry - slope * pad, 1e-6, 1.0);
    double high_radius = std::clamp(radius_exit + slope * pad, 1e-6, 1.0);
    Vec3 helper = std::abs(axis.z) < 0.8 ? Vec3{0, 0, 1} : Vec3{0, 1, 0};
    Vec3 u = normalized(cross(axis, helper));
    Vec3 v = cross(axis, u);
    Vec3 start = add(entry, scale(axis, -pad));
    Vec3 end = add(exit, scale(axis, pad));
    double height = length + 2 * pad;

    manifold::MeshGL64 mesh;
    mesh.numProp = 3;
    auto push = [&](Vec3 point) {
        mesh.vertProperties.push_back(point.x);
        mesh.vertProperties.push_back(point.y);
        mesh.vertProperties.push_back(point.z);
    };
    for (int i = 0; i < segments; ++i) {
        double angle = 2 * 3.14159265358979323846 * i / segments;
        Vec3 radial = add(scale(u, std::cos(angle)), scale(v, std::sin(angle)));
        push(add(start, scale(radial, low_radius)));
    }
    for (int i = 0; i < segments; ++i) {
        double angle = 2 * 3.14159265358979323846 * i / segments;
        Vec3 radial = add(scale(u, std::cos(angle)), scale(v, std::sin(angle)));
        push(add(end, scale(radial, high_radius)));
    }
    uint32_t bottom_center = static_cast<uint32_t>(2 * segments);
    uint32_t top_center = bottom_center + 1;
    push(start);
    push(add(start, scale(axis, height)));
    for (int i = 0; i < segments; ++i) {
        uint32_t next = static_cast<uint32_t>((i + 1) % segments);
        uint32_t low = static_cast<uint32_t>(i), low_next = next;
        uint32_t high = static_cast<uint32_t>(segments + i), high_next = static_cast<uint32_t>(segments) + next;
        mesh.triVerts.insert(mesh.triVerts.end(), {bottom_center, low_next, low});
        mesh.triVerts.insert(mesh.triVerts.end(), {top_center, high, high_next});
        mesh.triVerts.insert(mesh.triVerts.end(), {low, low_next, high_next, low, high_next, high});
    }
    mesh.tolerance = 1e-8;
    manifold::Manifold cutter(mesh);
    if (cutter.Status() != manifold::Manifold::Error::NoError || cutter.IsEmpty())
        throw std::runtime_error("Failed to construct a closed tunnel cutter");
    return cutter;
}

MeshData export_shape(const manifold::Manifold& shape) {
    if (shape.Status() != manifold::Manifold::Error::NoError || shape.IsEmpty())
        throw std::runtime_error("CSG produced an invalid or empty solid");
    auto mesh = shape.GetMeshGL64();
    if (mesh.NumVert() > max_vertices || mesh.NumTri() > max_triangles)
        throw std::runtime_error("CSG result exceeds the mesh budget");
    MeshData result;
    result.vertices.reserve(mesh.NumVert() * 3);
    for (size_t i = 0; i < mesh.NumVert(); ++i) {
        size_t offset = i * mesh.numProp;
        for (size_t axis = 0; axis < 3; ++axis) {
            double value = mesh.vertProperties[offset + axis];
            if (!std::isfinite(value) || std::abs(value) > 8192) throw std::runtime_error("CSG returned invalid coordinates");
            result.vertices.push_back(static_cast<float>(value));
        }
    }
    result.triangles.reserve(mesh.triVerts.size());
    for (uint64_t index : mesh.triVerts) {
        if (index > static_cast<uint64_t>(std::numeric_limits<int32_t>::max()))
            throw std::runtime_error("CSG index exceeds the supported range");
        result.triangles.push_back(static_cast<int32_t>(index));
    }
    result.volume = shape.Volume();
    return result;
}
}

Solid::Solid(std::vector<float> vertices, std::vector<int32_t> indices)
    : shape_(make_solid(vertices, indices)) { }

Solid::Solid(manifold::Manifold shape) : shape_(std::move(shape)) {
    if (shape_.Status() != manifold::Manifold::Error::NoError || shape_.IsEmpty())
        throw std::invalid_argument("Cannot create a solid from an invalid CSG result");
}

double Solid::subtract_tunnel(Vec3 entry, Vec3 exit, double radius_entry, double radius_exit, int segments) {
    std::lock_guard<std::mutex> lock(mutex_);
    manifold::Manifold result = shape_.Boolean(make_tunnel(entry, exit, radius_entry, radius_exit, segments), manifold::OpType::Subtract);
    if (result.Status() != manifold::Manifold::Error::NoError || result.IsEmpty())
        throw std::runtime_error("Tunnel subtraction failed; the source solid was preserved");
    if (result.NumTri() > max_triangles) throw std::runtime_error("Tunnel result exceeds the mesh budget");
    shape_ = std::move(result);
    return shape_.Volume();
}

double Solid::raise_rim(Vec3 center, Vec3 outward, double radius, double height, double volume_budget, int segments) {
    if (!std::isfinite(height) || height <= 0 || height > 0.05 || !std::isfinite(volume_budget) || volume_budget <= 0)
        throw std::invalid_argument("Invalid rim displacement budget");
    outward = normalized(outward);
    if (height < 1e-5) return volume();
    double width = std::min(radius * 0.3, height * 2);
    double bound = 3.14159265358979323846 * ((radius + width) * (radius + width) - radius * radius) * height;
    if (bound > volume_budget) {
        height *= std::sqrt(volume_budget / bound) * 0.8;
        width = std::min(radius * 0.3, height * 2);
        if (height < 1e-5) return volume();
    }
    double buried = std::max(1e-6, std::min(height * 0.1, 1e-5));
    Vec3 bottom = add(center, scale(outward, -buried)), top = add(center, scale(outward, height));
    auto outer = make_tunnel(bottom, top, radius + width, radius + width * 0.15, segments);
    auto inner = make_tunnel(add(bottom, scale(outward, -buried)), add(top, scale(outward, buried)), radius, radius, segments);
    auto ring = outer.Boolean(inner, manifold::OpType::Subtract);
    std::lock_guard<std::mutex> lock(mutex_);
    auto result = shape_.Boolean(ring, manifold::OpType::Add);
    double added = result.Volume() - shape_.Volume();
    if (result.Status() != manifold::Manifold::Error::NoError || result.IsEmpty() || result.NumTri() > max_triangles
            || !std::isfinite(added) || added < 0 || added > volume_budget * 1.00001)
        return shape_.Volume();
    shape_ = std::move(result);
    return shape_.Volume();
}

std::pair<manifold::Manifold, manifold::Manifold> Solid::split_by_plane(Vec3 normal, double offset) const {
    std::lock_guard<std::mutex> lock(mutex_);
    double length = std::sqrt(dot(normal, normal));
    if (!std::isfinite(offset) || !std::isfinite(length) || length < 1e-8)
        throw std::invalid_argument("Invalid fracture plane");
    normal = scale(normal, 1.0 / length);
    auto pieces = shape_.SplitByPlane({normal.x, normal.y, normal.z}, offset / length);
    if (pieces.first.Status() != manifold::Manifold::Error::NoError || pieces.second.Status() != manifold::Manifold::Error::NoError
            || pieces.first.IsEmpty() || pieces.second.IsEmpty()
            || pieces.first.NumTri() > max_triangles || pieces.second.NumTri() > max_triangles)
        throw std::runtime_error("Plane split produced an invalid fragment pair");
    return pieces;
}

MeshData Solid::export_mesh() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return export_shape(shape_);
}

double Solid::volume() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return shape_.Volume();
}

manifold::Manifold Solid::copy() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return shape_;
}
}
